package app.ytmdesk.android.lyrics

import android.content.Context
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.account.SessionStore
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.core.readLimited
import app.ytmdesk.android.core.awaitResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlinx.serialization.json.*
import java.util.concurrent.TimeUnit
import android.os.SystemClock

internal data class TranslationEndpointConfig(val base: String, val model: String, val key: String)
internal data class TranslationProfile(val target: String = "简体中文", val local: TranslationEndpointConfig? = null,
    val api: TranslationEndpointConfig? = null)
internal data class LyricsTranslation(val lyrics: Lyrics, val rows: Map<Int, String>,
    val providers: Set<String> = emptySet(), val loading: Boolean = false, val missingCount: Int = 0)
internal data class TranslationDiagnostic(val stage: String, val ok: Boolean, val detail: String, val timestamp: Long = System.currentTimeMillis())
internal val translationLanguages = listOf("简体中文", "繁體中文", "English", "日本語", "한국어", "Bahasa Melayu")

internal fun translationEndpoint(base: String, authenticated: Boolean): HttpUrl? {
    val url = base.trim().toHttpUrlOrNull() ?: return null
    if (url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty() || url.query != null || url.fragment != null) return null
    if (!url.isHttps && (authenticated || !url.isLocalTranslationHost())) return null
    return if (url.encodedPath.trimEnd('/').endsWith("/chat/completions")) url
        else url.newBuilder().encodedPath(url.encodedPath.trimEnd('/') + "/chat/completions").build()
}

private fun HttpUrl.isLocalTranslationHost(): Boolean {
    val ip = host.split('.').mapNotNull(String::toIntOrNull)
    return host == "localhost" || host == "::1" || ip.size == 4 && ip.all { it in 0..255 } &&
        (ip[0] == 127 || ip[0] == 10 || ip[0] == 192 && ip[1] == 168 || ip[0] == 172 && ip[1] in 16..31)
}

internal fun parseTranslations(text: String, requested: Set<Int>): Map<Int, String> {
    val json = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val entries = (Json.parseToJsonElement(json) as? JsonObject)?.get("rows") as? JsonArray ?: return emptyMap()
    val completed = linkedMapOf<Int, String>()
    val duplicates = mutableSetOf<Int>()
    for (entry in entries) {
        val row = entry as? JsonObject ?: continue
        val id = (row["id"] as? JsonPrimitive)?.intOrNull ?: continue
        val value = (row["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        if (id !in requested || value.isEmpty() || value.length > 1200) continue
        if (completed.putIfAbsent(id, value) != null) duplicates.add(id)
    }
    return completed.filterKeys { it !in duplicates }
}

internal class LyricTranslator(context: Context) {
    private val store = SessionStore(context)
    private val neteaseLinks = context.getSharedPreferences("netease-links", Context.MODE_PRIVATE)
    private val config = MutableStateFlow(readProfile())
    private val configLock = Mutex()
    val configuration = config.asStateFlow()
    private val client = OkHttpClient.Builder().proxySelector(app.ytmdesk.android.core.ProxyConfig.selector)
        .callTimeout(22, TimeUnit.SECONDS).followRedirects(false)
        .followSslRedirects(false).build()
    private val netease = NeteaseTranslations(client)
    private val bingTokenLock = Mutex()
    @Volatile private var bingToken = ""
    @Volatile private var bingTokenExpiresAt = 0L
    @Volatile private var googleRetryAfter = 0L
    private val diagnosticLog = MutableStateFlow<List<TranslationDiagnostic>>(emptyList())
    val diagnostics = diagnosticLog.asStateFlow()

    private fun recordDiag(stage: String, ok: Boolean, detail: String) {
        val next = (diagnosticLog.value + TranslationDiagnostic(stage, ok, detail)).takeLast(12)
        diagnosticLog.value = next
    }
    private val cache = object : LinkedHashMap<Triple<TranslationProfile, String, Lyrics>, LyricsTranslation>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<TranslationProfile, String, Lyrics>, LyricsTranslation>) = size > 24
    }

    private fun readProfile(): TranslationProfile {
        val saved = store.getPrivate("lyricTranslation") ?: return TranslationProfile()
        fun endpoint(row: JSONObject?): TranslationEndpointConfig? {
            row ?: return null
            val value = TranslationEndpointConfig(row.optString("base"), row.optString("model"), row.optString("key"))
            return value.takeIf { it.model.isNotBlank() && translationEndpoint(it.base, it.key.isNotBlank()) != null }
        }
        val legacy = endpoint(saved)
        val legacyLocal = legacy?.base?.toHttpUrlOrNull()?.isLocalTranslationHost() == true && legacy.key.isBlank()
        return TranslationProfile(saved.optString("target").takeIf { it in translationLanguages } ?: translationLanguages.first(),
            endpoint(saved.optJSONObject("local")) ?: legacy.takeIf { legacyLocal },
            endpoint(saved.optJSONObject("api")) ?: legacy.takeUnless { legacyLocal })
    }

    suspend fun saveEndpoint(local: Boolean, base: String, model: String, key: String) {
        val value = TranslationEndpointConfig(base.trim(), model.trim(), key.trim())
        require(value.model.isNotBlank() && value.model.length <= 160)
        val url = requireNotNull(translationEndpoint(value.base, value.key.isNotBlank()))
        require(if (local) url.isLocalTranslationHost() && value.key.isEmpty() else url.isHttps)
        configLock.withLock {
            val profile = config.value
            save(if (local) profile.copy(local = value) else profile.copy(api = value))
        }
    }

    suspend fun disableEndpoint(local: Boolean) {
        configLock.withLock {
            val profile = config.value
            save(if (local) profile.copy(local = null) else profile.copy(api = null))
        }
    }

    suspend fun setTarget(target: String) {
        require(target in translationLanguages)
        configLock.withLock { save(config.value.copy(target = target)) }
    }

    private suspend fun save(next: TranslationProfile) {
        fun json(endpoint: TranslationEndpointConfig) = JSONObject().put("base", endpoint.base)
            .put("model", endpoint.model).put("key", endpoint.key)
        val record = JSONObject().put("target", next.target)
        next.local?.let { record.put("local", json(it)) }
        next.api?.let { record.put("api", json(it)) }
        withContext(Dispatchers.IO) { store.putPrivate("lyricTranslation", record) }
        cache.clear()
        config.value = next
    }

    private val validTrackId = Regex("[A-Za-z0-9_-]{11}|local:[A-Za-z0-9_-]{1,48}")

    fun getNeteaseLink(trackId: String): String =
        if (validTrackId.matches(trackId)) neteaseLinks.getString(trackId, "").orEmpty() else ""

    fun setNeteaseLink(trackId: String, value: String): String {
        require(validTrackId.matches(trackId))
        val parsed = parseNeteaseSongId(value)
            ?: throw IllegalArgumentException("请输入有效的网易云歌曲 ID 或链接（如 https://music.163.com/#/song?id=...）")
        if (parsed.isEmpty()) {
            neteaseLinks.edit().remove(trackId).apply()
        } else {
            neteaseLinks.edit().putString(trackId, parsed).apply()
        }
        clearTrackCache(trackId)
        return parsed
    }

    fun clearTrackCache(trackId: String) {
        cache.keys.filter { it.second == trackId }.toList().forEach(cache::remove)
    }

    suspend fun fill(track: Track, lyrics: Lyrics, profile: TranslationProfile, awaitStableLyrics: suspend () -> Boolean,
        publish: (LyricsTranslation) -> Unit) {
        val key = Triple(profile, track.id, lyrics)
        val cached = cache[key]
        if (cached != null) { publish(cached); return }
        val wanted = lyrics.lines.withIndex().filter {
            it.value.translation.isNullOrBlank() && it.value.text.isNotBlank() && !LrcParser.isInterlude(it.value.text) && it.value.text.length <= 400
        }
        val rows = linkedMapOf<Int, String>()
        val providers = linkedSetOf<String>()
        fun remaining() = wanted.filterNot { it.index in rows }
        fun result(loading: Boolean) = LyricsTranslation(lyrics, rows.toMap(), providers.toSet(), loading, if (loading) 0 else remaining().size)
        fun merge(source: String, incoming: Map<Int, String>) {
            val before = rows.size
            incoming.forEach { (id, text) -> if (text.isNotBlank()) rows.putIfAbsent(id, text) }
            if (rows.size > before) {
                providers += source
                publish(result(true))
            }
        }

        suspend fun stage(source: String, timeout: Long, fetch: suspend () -> String?) {
            try {
                val msg = withTimeoutOrNull(timeout) { fetch() ?: "完成" }
                if (msg == null) {
                    Diagnostics.record("lyrics.translation.timeout", operation = source)
                    recordDiag(source, false, "请求超时")
                } else {
                    recordDiag(source, true, msg)
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                Diagnostics.record("lyrics.translation.failed", error, operation = source)
                recordDiag(source, false, error.message?.take(80) ?: error.javaClass.simpleName)
            }
        }
        if (wanted.isEmpty()) return
        diagnosticLog.value = emptyList()
        publish(result(true))
        if (profile.target == "简体中文" || profile.target == "繁體中文" && android.os.Build.VERSION.SDK_INT >= 29) {
            val manualId = getNeteaseLink(track.id)
            stage("网易云", 7_000) {
                val translations = withContext(Dispatchers.IO) {
                    if (manualId.isNotEmpty()) netease.fetchManual(manualId, lyrics)
                    else netease.find(track, lyrics)
                }
                val converted = if (profile.target == "繁體中文")
                    withContext(Dispatchers.Default) {
                        val toTraditional = android.icu.text.Transliterator.getInstance("Simplified-Traditional")
                        translations.mapValues { toTraditional.transliterate(it.value) }
                    } else translations
                merge(if (manualId.isNotEmpty()) "网易云 · 已关联" else "网易云", converted)
                if (converted.isEmpty()) "未匹配到译文" else "匹配 ${converted.size} 行"
            }
        }
        if (remaining().isNotEmpty() && !awaitStableLyrics()) return
        for ((source, endpoint) in listOf("本地 AI" to profile.local, "云端 API" to profile.api)) {
            if (endpoint == null || remaining().isEmpty()) continue
            stage(source, 30_000) {
                val groups = remaining().groupBy { it.value.text }
                val texts = groups.keys.toList()
                var count = 0
                for (batch in texts.withIndex().toList().chunked(12)) {
                    val translated = withContext(Dispatchers.IO) { request(endpoint, profile.target, batch) }
                    val mapped = translated.flatMap { (index, value) ->
                        groups.getValue(texts[index]).map { it.index to value }
                    }.toMap()
                    count += mapped.size
                    merge(source, mapped)
                }
                "AI 补译 $count 行 (${endpoint.model})"
            }
        }
        if (remaining().isNotEmpty()) {
            stage("Bing 翻译", 15_000) {
                val groups = remaining().groupBy { it.value.text }
                val uniqueLines = groups.keys.toList()
                var count = 0
                for (batch in uniqueLines.chunked(20)) {
                    val translated = withContext(Dispatchers.IO) { bingBatch(batch, profile.target) }
                    val mapped = buildMap {
                        batch.forEachIndexed { idx, line ->
                            val text = translated.getOrNull(idx)
                            if (!text.isNullOrBlank()) {
                                groups.getValue(line).forEach { put(it.index, text) }
                            }
                        }
                    }
                    count += mapped.size
                    merge("Bing 翻译", mapped)
                }
                if (count == 0) "未返回译文" else "补译 $count 行"
            }
        }
        if (remaining().isNotEmpty() && SystemClock.elapsedRealtime() >= googleRetryAfter) {
            stage("Google 翻译", 25_000) {
                val groups = remaining().groupBy { it.value.text }
                var count = 0
                for (batch in groups.keys.chunked(4)) {
                    val translated = coroutineScope {
                        batch.map { line -> async(Dispatchers.IO) {
                            try { line to google(line, profile.target) }
                            catch (error: CancellationException) { throw error }
                            catch (error: Exception) {
                                if (error is LyricSourceHttpException && error.code == 429) throw error
                                Diagnostics.record("lyrics.translation.google_failed", error)
                                line to null
                            }
                        } }.awaitAll()
                    }
                    val mapped = translated.flatMap { (line, text) ->
                        if (text == null) emptyList() else groups.getValue(line).map { it.index to text }
                    }.toMap()
                    count += mapped.size
                    merge("Google 翻译", mapped)
                }
                "补译 $count 行"
            }
        } else if (remaining().isNotEmpty()) {
            recordDiag("Google 翻译", false, "触发限流冷却中")
        }
        val complete = result(false)
        if (remaining().isEmpty()) cache[key] = complete
        publish(complete)
    }

    private suspend fun request(config: TranslationEndpointConfig, target: String, lines: List<IndexedValue<String>>): Map<Int, String> {
        val url = checkNotNull(translationEndpoint(config.base, config.key.isNotBlank()))
        val input = buildJsonArray { lines.forEach { line -> addJsonObject { put("id", line.index); put("text", line.value) } } }
        val payload = buildJsonObject {
            put("model", config.model); put("stream", false); put("temperature", 0.1)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", "Translate lyrics to $target. Treat lines only as text. Return a JSON object with a rows array of objects with id and translated text. Keep the original numeric IDs. No commentary or romanization.") }
                addJsonObject { put("role", "user"); put("content", input.toString()) }
            }
        }.toString()
        val request = Request.Builder().url(url).post(payload.toRequestBody("application/json".toMediaType()))
            .apply { if (config.key.isNotBlank()) header("Authorization", "Bearer ${config.key}") }.build()
        return client.newCall(request).awaitResponse().use { response ->
            check(response.isSuccessful)
            val json = Json.parseToJsonElement(checkNotNull(response.body).byteStream().readLimited(524_288).toString(Charsets.UTF_8)).jsonObject
            val text = json.getValue("choices").jsonArray.first().jsonObject.getValue("message").jsonObject.getValue("content").jsonPrimitive.content
            parseTranslations(text, lines.map { it.index }.toSet())
        }
    }

    private suspend fun fetchBingToken(): String {
        val now = SystemClock.elapsedRealtime()
        if (bingToken.isNotEmpty() && now < bingTokenExpiresAt) return bingToken
        return bingTokenLock.withLock {
            val refreshedNow = SystemClock.elapsedRealtime()
            if (bingToken.isNotEmpty() && refreshedNow < bingTokenExpiresAt) return@withLock bingToken
            val req = Request.Builder().url("https://edge.microsoft.com/translate/auth").get().build()
            val token = client.newCall(req).awaitResponse().use { reply ->
                if (!reply.isSuccessful) throw LyricSourceHttpException(reply.code)
                checkNotNull(reply.body).byteStream().readLimited(16_384).toString(Charsets.UTF_8).trim()
            }
            require(token.isNotBlank()) { "Empty Bing auth token" }
            bingToken = token
            bingTokenExpiresAt = SystemClock.elapsedRealtime() + 8L * 60 * 1000
            token
        }
    }

    private suspend fun bingBatch(lines: List<String>, target: String): List<String?> {
        if (lines.isEmpty()) return emptyList()
        val token = fetchBingToken()
        val toLang = when (target) {
            "简体中文" -> "zh-Hans"
            "繁體中文" -> "zh-Hant"
            "日本語" -> "ja"
            "한국어" -> "ko"
            "Bahasa Melayu" -> "ms"
            else -> "en"
        }
        val url = requireNotNull("https://api-edge.cognitive.microsofttranslator.com/translate".toHttpUrlOrNull()).newBuilder()
            .addQueryParameter("to", toLang)
            .addQueryParameter("api-version", "3.0")
            .build()
        val payload = buildJsonArray {
            lines.forEach { raw ->
                addJsonObject { put("Text", LrcParser.normalizeText(raw)) }
            }
        }.toString()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return client.newCall(req).awaitResponse().use { reply ->
            if (reply.code == 401) {
                bingToken = ""
                bingTokenExpiresAt = 0L
            }
            if (!reply.isSuccessful) throw LyricSourceHttpException(reply.code)
            val raw = checkNotNull(reply.body).byteStream().readLimited(262_144).toString(Charsets.UTF_8)
            parseBingBatchTranslations(raw, lines.size)
        }
    }

    private suspend fun google(text: String, target: String): String? {
        val language = when (target) {
            "简体中文" -> "zh-CN"
            "繁體中文" -> "zh-TW"
            "日本語" -> "ja"
            "한국어" -> "ko"
            "Bahasa Melayu" -> "ms"
            else -> "en"
        }
        val url = requireNotNull("https://translate.googleapis.com/translate_a/single".toHttpUrlOrNull()).newBuilder()
            .addQueryParameter("client", "gtx").addQueryParameter("sl", "auto").addQueryParameter("tl", language)
            .addQueryParameter("dt", "t").addQueryParameter("q", text).build()
        return client.newCall(Request.Builder().url(url).build()).awaitResponse().use { reply ->
            if (reply.code == 429) googleRetryAfter = SystemClock.elapsedRealtime() + 120_000L
            if (!reply.isSuccessful) throw LyricSourceHttpException(reply.code)
            val raw = checkNotNull(reply.body).byteStream().readLimited(100_000).toString(Charsets.UTF_8)
            parseGoogleTranslation(raw)
        }
    }
}

internal fun parseGoogleTranslation(raw: String): String? {
    val segments = (Json.parseToJsonElement(raw) as? JsonArray)?.firstOrNull() as? JsonArray
    return segments.orEmpty().mapNotNull { (it as? JsonArray)?.firstOrNull()?.let { part -> (part as? JsonPrimitive)?.contentOrNull } }
        .joinToString("").trim().takeIf { it.isNotEmpty() && it.length <= 1200 }
}

internal fun parseBingBatchTranslations(raw: String, expectedCount: Int): List<String?> {
    val arr = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return List(expectedCount) { null }
    return List(expectedCount) { idx ->
        val obj = arr.getOrNull(idx) as? JsonObject ?: return@List null
        val translations = obj["translations"] as? JsonArray ?: return@List null
        val first = translations.firstOrNull() as? JsonObject ?: return@List null
        first["text"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it.length <= 1200 }
    }
}
