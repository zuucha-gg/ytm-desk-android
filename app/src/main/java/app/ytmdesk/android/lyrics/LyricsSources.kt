package app.ytmdesk.android.lyrics

import android.content.Context
import app.ytmdesk.android.account.SessionStore
import app.ytmdesk.android.catalog.Track
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

data class LyricsCandidate(val key: String, val raw: String, val lyrics: Lyrics, val pinned: Boolean = false) {
    val service get() = when (key.substringBefore(':')) {
        "better", "qq", "kugou", "golyrics", "binimum", "musixmatch" -> "Better Lyrics"
        "unison" -> "Unison"
        "limusic" -> "Limusic"
        "lyricsplus" -> "LyricsPlus"
        "boidu" -> "Boidu"
        "lrclib" -> "LRCLIB"
        "youtube" -> "YouTube Music"
        "captions" -> "YouTube 字幕"
        "pc-cache" -> "电脑缓存"
        else -> "本地歌词"
    }
    val quality get() = if (pinned) -1 else if (lyrics.lines.any { it.words.isNotEmpty() }) 0 else if (lyrics.synced) 1 else 2
    fun labelParts(translate: (String) -> String): Pair<String, String> {
        val timing = when {
            lyrics.instrumental -> "纯音乐"
            lyrics.lines.any { it.words.isNotEmpty() } -> "逐字 / 音节"
            lyrics.synced -> "逐行同步"
            else -> "文本"
        }
        val source = translate(lyrics.source)
        val time = translate(timing)
        return source to if (lyrics.instrumental) time else "$time · ${translate("${lyrics.lines.size} 行")}"
    }
}

internal class LyricSourceHttpException(val code: Int) : java.io.IOException("Lyrics HTTP $code")

internal data class ManualLyric(
    val id: String, val service: String, val title: String, val artist: String,
    val videoId: String? = null, val duration: Int? = null, val lyrics: List<LyricsCandidate> = emptyList(),
    val timing: String = "",
)

internal data class ManualLyricResults(val entries: List<ManualLyric>, val unavailable: List<String>)

/** Service names are shared with desktop; provider transport formats stay private to this adapter. */
class LyricsSources(context: Context) {
    private val secrets = SessionStore(context)
    private val http = HttpClient(OkHttp) {
        engine { config { proxySelector(app.ytmdesk.android.core.ProxyConfig.selector) } }
        install(HttpTimeout) { requestTimeoutMillis = 25_000; connectTimeoutMillis = 10_000 }
    }
    private val origin = "https://lyrics.api.dacubeking.com"
    fun hasAuthorization(): Boolean = token().isNotBlank()
    fun close() = http.close()
    private fun token(): String {
        val saved = secrets.getPrivate("betterlyrics") ?: return ""
        return saved.optString("jwt").takeIf { saved.optLong("expires") > System.currentTimeMillis() + 60_000 }.orEmpty()
    }
    suspend fun authorize(challenge: String) = withContext(Dispatchers.IO) {
        require(challenge.length in 10..8192)
        val response = http.post("$origin/verify-turnstile") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("token", challenge) }.toString())
        }
        check(response.status.value == 200) { "验证服务拒绝请求 (${response.status.value})" }
        val jwt = Json.parseToJsonElement(response.bodyAsText()).jsonObject["jwt"]?.jsonPrimitive?.contentOrNull.orEmpty()
        require(jwt.length in 20..8192)
        val parts = jwt.split('.')
        require(parts.size >= 2)
        val payload = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        val expSec = Json.parseToJsonElement(payload.toString(Charsets.UTF_8)).jsonObject["exp"]?.jsonPrimitive?.longOrNull
        val expires = requireNotNull(expSec) * 1000
        require(expires > System.currentTimeMillis() + 60_000)
        secrets.putPrivate("betterlyrics", org.json.JSONObject().put("jwt", jwt).put("expires", expires))
    }
    suspend fun lrclib(track: Track, duration: Int): List<LyricsCandidate> {
        val artist = cleanLyricArtist(track.artist)
        val titles = lyricTitles(track.title)
        if (titles.isEmpty()) return emptyList()
        fun decode(row: JsonObject): List<LyricsCandidate> {
            return listOf("syncedLyrics", "plainLyrics").mapNotNull { field ->
                val id = row["id"]?.jsonPrimitive?.contentOrNull ?: "exact"
                candidate("lrclib:$id:$field", row[field]?.jsonPrimitive?.contentOrNull, "LRCLIB")
            }
        }
        val exact = http.get("https://lrclib.net/api/get") {
            timeout { requestTimeoutMillis = 8000 }
            parameter("track_name", titles.first())
            parameter("artist_name", artist)
            if (duration > 0) parameter("duration", duration)
        }
        if (exact.status.value == 200) {
            val record = Json.parseToJsonElement(exact.bodyAsText()).jsonObject
            if (rankLrclib(record, track, duration) != null) decode(record).takeIf { it.isNotEmpty() }?.let { return it }
        } else if (exact.status.value !in setOf(400, 404)) throw LyricSourceHttpException(exact.status.value)
        for (title in titles.asReversed()) {
            val response = http.get("https://lrclib.net/api/search") {
                timeout { requestTimeoutMillis = 8000 }
                parameter("track_name", title)
            }
            if (response.status.value == 404) continue
            if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
            val ranked = Json.parseToJsonElement(response.bodyAsText()).jsonArray.mapNotNull { entry ->
                val row = entry as? JsonObject ?: return@mapNotNull null
                rankLrclib(row, track, duration)?.let { row to it }
            }.sortedByDescending { it.second }
            ranked.take(5).flatMap { decode(it.first) }.distinctBy { it.raw }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    internal suspend fun manualSearch(title: String, artist: String): ManualLyricResults = supervisorScope {
        require(title.isNotBlank() && title.length <= 250 && artist.length <= 180)
        fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
        fun JsonObject.length() = (get("duration") as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 1.0..3600.0 }?.toInt()
        val query = listOf(title, artist).filter(String::isNotBlank).joinToString(" ")
        val lrclib = async {
            val response = http.get("https://lrclib.net/api/search") {
                timeout { requestTimeoutMillis = 8000 }
                parameter("q", query)
            }
            if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
            Json.parseToJsonElement(response.bodyAsText()).jsonArray.take(25).mapNotNull { entry ->
                val row = entry as? JsonObject ?: return@mapNotNull null
                val id = row.field("id").takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: return@mapNotNull null
                val versions = listOf("syncedLyrics", "plainLyrics").mapNotNull { field ->
                    candidate("lrclib:$id:$field", row.field(field), "LRCLIB")
                }
                if (versions.isEmpty()) null else ManualLyric(id, "LRCLIB", row.field("trackName"), row.field("artistName"),
                    duration = row.length(), lyrics = versions, timing = if (versions.any { it.lyrics.synced }) "逐行同步" else "文本")
            }
        }
        val unison = async {
            val data = unisonRequest("/lyrics/search") { parameter("q", query); parameter("limit", 25) }
            (data as? JsonArray).orEmpty().take(25).mapNotNull { entry ->
                val row = entry as? JsonObject ?: return@mapNotNull null
                val id = row.field("id").takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: return@mapNotNull null
                val video = row.field("videoId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return@mapNotNull null
                val timing = when (row.field("syncType")) {
                    "richsync", "wordsync" -> "逐字 / 音节"
                    "linesync" -> "逐行同步"
                    else -> "文本"
                }
                ManualLyric(id, "Unison", row.field("song"), row.field("artist"), video, row.length(), timing = timing)
            }
        }
        val entries = mutableListOf<ManualLyric>()
        val unavailable = mutableListOf<String>()
        for ((name, task) in listOf("Unison" to unison, "LRCLIB" to lrclib)) {
            try { entries += task.await() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { unavailable += name }
        }
        ManualLyricResults(entries.distinctBy { it.service to it.id }, unavailable)
    }

    internal suspend fun loadManual(entry: ManualLyric): LyricsCandidate? {
        entry.lyrics.minByOrNull { it.quality }?.let { return it }
        require(entry.service == "Unison" && entry.id.matches(Regex("[0-9]{1,20}")))
        val row = unisonRequest("/lyrics/${entry.id}") as? JsonObject ?: return null
        val video = (row["videoId"] as? JsonPrimitive)?.contentOrNull
        if (!video.isNullOrBlank() && video != entry.videoId) return null
        val raw = (row["lyrics"] as? JsonPrimitive)?.contentOrNull
        return candidate("unison:${entry.id}", raw, "Unison")
    }

    private suspend fun unisonRequest(path: String, configure: HttpRequestBuilder.() -> Unit = {}): JsonElement? {
        var failure: Exception? = null
        var notFound = false
        for (host in listOf("https://unison.betterlyrics.org", "https://unison.boidu.dev")) {
            try {
                val response = http.get(host + path) {
                    timeout { requestTimeoutMillis = 8000 }
                    configure()
                }
                when (val status = response.status.value) {
                    200 -> {
                        val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
                        if (root["success"]?.jsonPrimitive?.booleanOrNull != false) return root["data"]
                        notFound = true
                    }
                    404, 410 -> notFound = true
                    else -> throw LyricSourceHttpException(status)
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (error is LyricSourceHttpException && error.code < 500) throw error
                failure = error
            }
        }
        if (!notFound) failure?.let { throw it }
        return null
    }

    suspend fun unison(track: Track, duration: Int, emit: suspend (List<LyricsCandidate>) -> Unit): List<LyricsCandidate> = coroutineScope {
        suspend fun <T> attempt(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { Result.failure(error) }
        val primary = async { attempt {
            unisonRequest("/lyrics") {
                parameter("v", track.id)
                parameter("song", lyricTitles(track.title).firstOrNull() ?: track.title)
                parameter("artist", cleanLyricArtist(track.artist))
                if (duration > 0) parameter("duration", duration)
            } as? JsonObject
        } }
        val variants = async { attempt {
            unisonRequest("/lyrics/variants/${track.id}") { parameter("limit", 30) }
        } }
        val results = linkedMapOf<String, LyricsCandidate>()
        suspend fun add(row: JsonObject?) {
            if (row == null) return
            val video = row["videoId"]?.jsonPrimitive?.contentOrNull
            if (!video.isNullOrBlank() && video != track.id) return
            val id = row["id"]?.jsonPrimitive?.contentOrNull ?: "primary"
            val lyrics = candidate("unison:$id", row["lyrics"]?.jsonPrimitive?.contentOrNull, "Unison") ?: return
            if (results.putIfAbsent(lyrics.key, lyrics) == null) emit(listOf(lyrics))
        }
        val best = primary.await()
        add(best.getOrNull())
        val listed = variants.await()
        val data = listed.getOrNull()
        val rows = (data as? JsonArray) ?: (data as? JsonObject)?.get("variants") as? JsonArray
        val discovered = rows.orEmpty().take(30).mapNotNull { it as? JsonObject }
        val matches = if (discovered.isNotEmpty()) discovered else {
            val title = lyricTitles(track.title).lastOrNull().orEmpty()
            val search = if (title.isBlank()) null else attempt {
                unisonRequest("/lyrics/search") {
                    parameter("q", listOf(title, cleanLyricArtist(track.artist)).filter(String::isNotBlank).joinToString(" "))
                    parameter("limit", 25)
                }
            }.getOrNull()
            (search as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .filter { it["videoId"]?.jsonPrimitive?.contentOrNull == track.id }
        }
        for (batch in matches.chunked(4)) {
            val requests = batch.map { row ->
                async { attempt {
                    val video = row["videoId"]?.jsonPrimitive?.contentOrNull
                    val id = row["id"]?.jsonPrimitive?.contentOrNull
                    if (id == null || !id.matches(Regex("[0-9]{1,20}")) || (!video.isNullOrBlank() && video != track.id)) null
                    else if ((row["lyrics"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true) row
                    else unisonRequest("/lyrics/$id") as? JsonObject
                } }
            }
            requests.forEach { add(it.await().getOrNull()) }
        }
        if (results.isEmpty() && best.isFailure && listed.isFailure) listed.getOrThrow()
        results.values.toList()
    }

    suspend fun better(track: Track, duration: Int, onMetadata: (JsonObject) -> Unit, emit: suspend (List<LyricsCandidate>) -> Unit) {
        val jwt = token()
        check(jwt.isNotBlank()) { "Better Lyrics 尚未授权" }
        val form = Parameters.build {
            append("videoId", track.id); append("song", track.title); append("artist", cleanLyricArtist(track.artist))
            if (duration > 0) append("duration", duration.toString())
            append("alwaysFetchMetadata", "true"); append("token", jwt)
        }
        http.preparePost("$origin/v2/lyrics") { setBody(FormDataContent(form)) }.execute { response ->
        if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
        val channel = response.bodyAsChannel()
        val block = StringBuilder(); var received = 0
        suspend fun publish() {
            val event = block.toString()
            eventPayload(event, "metadata")?.let(onMetadata)
            parseEvent(event).takeIf { it.isNotEmpty() }?.let { emit(it) }
        }
        while (true) {
            val line = channel.readUTF8Line(2_000_001) ?: break
            received += line.length
            require(received <= 8_000_000) { "歌词响应过大" }
            if (line.isBlank()) { publish(); block.setLength(0) }
            else block.appendLine(line)
        }
        publish()
        }
    }

    internal suspend fun publicBetter(track: Track, duration: Int): LyricsCandidate? {
        val title = lyricTitles(track.title).lastOrNull() ?: return null
        val response = http.get("https://api.betterlyrics.org/getLyrics") {
            timeout { requestTimeoutMillis = 8_000 }
            parameter("s", title)
            parameter("a", cleanLyricArtist(track.artist))
            parameter("al", "")
            parameter("d", duration)
        }
        if (response.status.value in setOf(404, 410)) return null
        if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
        val raw = response.bodyAsText().takeIf { it.length <= 2_000_000 } ?: return null
        return parsePublicBetter(raw)
    }

    internal suspend fun limusic(track: Track): LyricsCandidate? {
        if (!track.id.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
        val response = http.get("https://lyrics.limusic.app/v1/lyrics/${track.id}") {
            timeout { requestTimeoutMillis = 8_000 }
        }
        if (response.status.value in setOf(404, 410)) return null
        if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
        val raw = response.bodyAsText().takeIf { it.length <= 2_000_000 } ?: return null
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val ttml = obj["ttml"]?.jsonPrimitive?.contentOrNull
        val lrc = obj["lrc"]?.jsonPrimitive?.contentOrNull ?: obj["lyrics"]?.jsonPrimitive?.contentOrNull
        val lyricId = obj["id"]?.jsonPrimitive?.contentOrNull ?: track.id
        return candidate("limusic:$lyricId", ttml ?: lrc, "Limusic")
    }

    internal suspend fun voteLimusic(lyricId: String, vote: String): Boolean = runCatching {
        val cleanId = lyricId.removePrefix("limusic:")
        if (cleanId.isBlank()) return@runCatching false
        val resp = http.post("https://lyrics.limusic.app/v1/lyrics/$cleanId/vote") {
            timeout { requestTimeoutMillis = 6_000 }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("vote", vote) }.toString())
        }
        resp.status.value in 200..299
    }.getOrDefault(false)

    internal suspend fun reportLimusic(lyricId: String, reason: String): Boolean = runCatching {
        val cleanId = lyricId.removePrefix("limusic:")
        if (cleanId.isBlank()) return@runCatching false
        val resp = http.post("https://lyrics.limusic.app/v1/lyrics/$cleanId/report") {
            timeout { requestTimeoutMillis = 6_000 }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("reason", reason) }.toString())
        }
        resp.status.value in 200..299
    }.getOrDefault(false)

    internal suspend fun lyricsPlus(track: Track, duration: Int): LyricsCandidate? {
        val title = lyricTitles(track.title).firstOrNull() ?: return null
        val response = http.get("https://lyricsplus.binimum.org/v2/lyrics/get") {
            timeout { requestTimeoutMillis = 8_000 }
            parameter("title", title)
            parameter("artist", cleanLyricArtist(track.artist))
            if (duration > 0) parameter("duration", duration)
            if (track.id.matches(Regex("[A-Za-z0-9_-]{11}"))) parameter("videoId", track.id)
        }
        if (response.status.value in setOf(404, 410)) return null
        if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
        val raw = response.bodyAsText().takeIf { it.length <= 2_000_000 } ?: return null
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val ttml = obj["ttml"]?.jsonPrimitive?.contentOrNull
        val lrc = obj["lyrics"]?.jsonPrimitive?.contentOrNull ?: obj["lrc"]?.jsonPrimitive?.contentOrNull
        if (ttml != null || lrc != null) {
            return candidate("lyricsplus:v2", ttml ?: lrc, "LyricsPlus")
        }
        val arr = obj["lyrics"] as? JsonArray ?: obj["lines"] as? JsonArray ?: return null
        val builtLrc = buildString {
            for (elem in arr) {
                val item = elem as? JsonObject ?: continue
                val startMs = item["time"]?.jsonPrimitive?.longOrNull ?: item["startTimeMs"]?.jsonPrimitive?.longOrNull ?: continue
                val txt = item["text"]?.jsonPrimitive?.contentOrNull ?: item["words"]?.jsonPrimitive?.contentOrNull ?: ""
                val min = startMs / 60_000
                val sec = (startMs % 60_000) / 1000
                val cs = (startMs % 1000) / 10
                append("[%02d:%02d.%02d]%s\n".format(min, sec, cs, txt))
            }
        }
        return candidate("lyricsplus:lines", builtLrc, "LyricsPlus")
    }

    internal suspend fun boidu(track: Track, duration: Int): LyricsCandidate? {
        val title = lyricTitles(track.title).lastOrNull() ?: return null
        val response = http.get("https://lyrics-api.boidu.dev/getLyrics") {
            timeout { requestTimeoutMillis = 8_000 }
            parameter("s", title)
            parameter("a", cleanLyricArtist(track.artist))
            if (duration > 0) parameter("d", duration)
        }
        if (response.status.value in setOf(404, 410)) return null
        if (response.status.value != 200) throw LyricSourceHttpException(response.status.value)
        val raw = response.bodyAsText().takeIf { it.length <= 2_000_000 } ?: return null
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val payload = obj["ttml"]?.jsonPrimitive?.contentOrNull
            ?: obj["lrc"]?.jsonPrimitive?.contentOrNull
            ?: obj["lyrics"]?.jsonPrimitive?.contentOrNull
        return candidate("boidu:primary", payload, "Boidu")
    }

    companion object {
        internal fun parsePublicBetter(raw: String): LyricsCandidate? {
            val json = Json.parseToJsonElement(raw) as? JsonObject ?: return null
            return candidate("better:public", (json["ttml"] as? JsonPrimitive)?.contentOrNull, "Better Lyrics")
        }
        fun candidate(key: String, raw: String?, source: String): LyricsCandidate? {
            if (raw.isNullOrBlank()) return null
            if (key.startsWith("pc-cache:")) {
                val lyrics = runCatching { DesktopLyrics.decode(Json.parseToJsonElement(raw).jsonObject, null) }.getOrNull() ?: return null
                return LyricsCandidate(key, raw, lyrics)
            }
            val lyrics = try { RichLyricsParser.parse(raw, source) } catch (_: Exception) { return null }
            return lyrics.takeIf { it.lines.isNotEmpty() }?.let { LyricsCandidate(key, raw, it) }
        }
        private fun eventPayload(block: String, type: String): JsonObject? {
            if (!block.lineSequence().any { it.startsWith("event:") && it.removePrefix("event:").trim() == type }) return null
            val data = block.lineSequence().filter { it.startsWith("data:") }.joinToString("\n") { it.removePrefix("data:").trim() }
            return runCatching { Json.parseToJsonElement(data) as? JsonObject }.getOrNull()
        }
        fun parseEvent(block: String): List<LyricsCandidate> {
            val json = eventPayload(block, "provider") ?: return emptyList()
            return runCatching {
                val provider = json["provider"]?.jsonPrimitive?.content.orEmpty()
                val names = mapOf("qq" to "Better Lyrics Portato", "kugou" to "Better Lyrics Legato", "golyrics" to "Better Lyrics", "binimum" to "BiniLyrics", "musixmatch" to "Musixmatch", "lrclib" to "LRCLIB")
                val source = names[provider] ?: return emptyList()
                val rows = json["results"] as? JsonObject ?: return emptyList()
                val keys = when(provider) { "musixmatch" -> listOf("wordByWord", "synced"); "lrclib" -> listOf("synced", "plain"); else -> listOf("lyrics") }
                val prefix = if (provider == "lrclib") "better:lrclib" else provider
                keys.mapNotNull { key ->
                    val payload = when (val value = rows[key]) {
                        is JsonPrimitive -> value.contentOrNull
                        is JsonObject -> ((value["lyrics"] ?: value["ttml"]) as? JsonPrimitive)?.contentOrNull
                        else -> null
                    }
                    candidate("$prefix:$key", payload, source)
                }
            }.getOrDefault(emptyList())
        }
    }
}
