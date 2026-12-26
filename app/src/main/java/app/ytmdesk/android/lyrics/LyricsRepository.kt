package app.ytmdesk.android.lyrics

import android.content.Context
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.catalog.YouTubeGateway
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.*
import java.io.File

internal data class LyricLibraryEntry(val id: String, val fileName: String, val title: String, val artist: String,
    val source: String, val desktop: Boolean, val pinned: Boolean, val bytes: Long, val bundled: Boolean = false)

class LyricsRepository(context: Context) {
    private val folder = File(context.filesDir, "lyrics").apply { mkdirs() }
    private val desktopFolder = File(context.filesDir, "pc-lyrics")
    private val bundled = BundledLyrics(context.assets)
    val sources = LyricsSources(context)
    private val preferences = context.getSharedPreferences("lyric-sources", Context.MODE_PRIVATE)
    private val defaults = listOf("电脑缓存", "Better Lyrics", "AMLL TTML", "Unison", "Limusic", "酷狗 KRC", "LyricsPlus", "Boidu", "YouTube 字幕", "LRCLIB", "YouTube Music", "本地歌词")
    private val online = defaults.filterNot { it == "电脑缓存" || it == "本地歌词" }.toSet()
    private val order = MutableStateFlow(
        (preferences.getString("order", "").orEmpty().split('\n').filter { it in defaults } + defaults).distinct()
    )
    val sourceOrder = order.asStateFlow()
    private val disabled = MutableStateFlow(preferences.getStringSet("disabled", emptySet()).orEmpty().intersect(online))
    val disabledSources = disabled.asStateFlow()

    fun setSourceEnabled(name: String, enabled: Boolean) {
        if (name !in online) return
        val next = if (enabled) disabled.value - name else disabled.value + name
        disabled.value = next
        preferences.edit().putStringSet("disabled", next).apply()
    }

    fun moveSource(name: String, delta: Int) {
        val list = order.value.toMutableList()
        val from = list.indexOf(name)
        val to = from + delta
        if (from !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(from))
        storeOrder(list)
    }
    fun resetSourceOrder() = storeOrder(defaults)
    private fun storeOrder(list: List<String>) {
        order.value = list
        preferences.edit().putString("order", list.joinToString("\n")).apply()
    }
    fun sorted(rows: Collection<LyricsCandidate>): List<LyricsCandidate> {
        val groups = order.value
        return rows.sortedWith(compareBy<LyricsCandidate> { it.quality }
            .thenBy { groups.indexOf(it.service).takeIf { rank -> rank >= 0 } ?: groups.size }
            .thenBy { priority(it.key) })
    }
    private val storageLock = Mutex()
    private val safeStorageId = Regex("[A-Za-z0-9_-]{11}|local:[A-Za-z0-9_-]{1,48}")
    private val safeFileBase = Regex("[A-Za-z0-9_-]{11}|local_[A-Za-z0-9_-]{1,48}")

    private fun local(id: String): File {
        require(safeStorageId.matches(id))
        return File(folder, "${id.replace(':', '_')}.json")
    }
    internal suspend fun library(known: List<Track>): List<LyricLibraryEntry> = withContext(Dispatchers.IO) {
        val metadata = known.associateBy { it.id }.toMutableMap()
        val entries = mutableListOf<LyricLibraryEntry>()
        val videoId = Regex("[A-Za-z0-9_-]{11}")
        for (directory in desktopFolder.listFiles().orEmpty()) {
            currentCoroutineContext().ensureActive()
            val id = directory.name
            if (!videoId.matches(id) || !directory.isDirectory) continue
            for (file in directory.listFiles().orEmpty()) {
                if (!file.name.matches(Regex("[a-f0-9]{64}\\.json")) || file.length() !in 1..6_000_000) continue
                val entry = runCatching {
                    val row = Json.parseToJsonElement(file.readText()).jsonObject
                    val track = row["track"]?.jsonObject ?: return@runCatching null
                    if (track["id"]?.jsonPrimitive?.contentOrNull != id) return@runCatching null
                    val title = track["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { id }
                    val artist = track["artist"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val lyrics = (row["enriched"] as? JsonObject) ?: (row["original"] as? JsonObject)
                    metadata.putIfAbsent(id, Track(id, title, artist))
                    LyricLibraryEntry(id, file.name, title, artist, lyrics?.get("source")?.jsonPrimitive?.contentOrNull.orEmpty(),
                        desktop = true, pinned = false, bytes = file.length())
                }.getOrNull()
                entry?.let(entries::add)
            }
        }
        val synced = entries.map { it.id to it.fileName }.toSet()
        for (entry in bundled.library()) {
            if ((entry.id to entry.fileName) !in synced) entries += entry
            metadata.putIfAbsent(entry.id, Track(entry.id, entry.title, entry.artist))
        }
        for (file in folder.listFiles().orEmpty()) {
            currentCoroutineContext().ensureActive()
            val rawName = file.nameWithoutExtension
            if (file.extension != "json" || !safeFileBase.matches(rawName) || file.length() !in 1..4_000_000) continue
            val id = if (rawName.startsWith("local_")) "local:${rawName.removePrefix("local_")}" else rawName
            val entry = runCatching {
                val row = Json.parseToJsonElement(file.readText()).jsonObject
                val title = row["title"]?.jsonPrimitive?.contentOrNull ?: metadata[id]?.title ?: id
                val artist = row["artist"]?.jsonPrimitive?.contentOrNull ?: metadata[id]?.artist.orEmpty()
                LyricLibraryEntry(id, file.name, title, artist, row["source"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    desktop = false, pinned = row["pinned"]?.jsonPrimitive?.booleanOrNull == true, bytes = file.length())
            }.getOrNull()
            entry?.let(entries::add)
        }
        entries.sortedWith(compareBy<LyricLibraryEntry> { it.title.lowercase() }.thenBy { it.desktop }.thenBy { it.source })
    }

    internal suspend fun exportLrc(entry: LyricLibraryEntry): String = withContext(Dispatchers.IO) {
        storageLock.withLock {
            val content = if (entry.bundled) bundled.read(entry) else {
                val path = if (entry.desktop) {
                    require(entry.id.matches(Regex("[A-Za-z0-9_-]{11}")) && entry.fileName.matches(Regex("[a-f0-9]{64}\\.json")))
                    File(File(desktopFolder, entry.id), entry.fileName)
                } else local(entry.id)
                check(path.length() in 1..6_000_000)
                path.readText()
            }
            val record = Json.parseToJsonElement(content).jsonObject
            val parsed = if (entry.desktop) DesktopLyrics.decode(record, entry.id) else {
                val raw = record.getValue("raw").jsonPrimitive.content
                LyricsSources.candidate("export", raw, entry.source)?.lyrics
            }
            formatLrc(entry.title, entry.artist, checkNotNull(parsed))
        }
    }

    internal suspend fun removeLibraryEntry(entry: LyricLibraryEntry): Boolean = withContext(Dispatchers.IO) {
        if (entry.bundled) return@withContext false
        storageLock.withLock {
            if (entry.desktop) {
                require(entry.id.matches(Regex("[A-Za-z0-9_-]{11}")) && entry.fileName.matches(Regex("[a-f0-9]{64}\\.json")))
                val directory = File(desktopFolder, entry.id)
                val removed = File(directory, entry.fileName).delete()
                if (removed && directory.list()?.isEmpty() == true) directory.delete()
                removed
            } else {
                val file = local(entry.id)
                val present = file.exists()
                if (present) android.util.AtomicFile(file).delete()
                present && !file.exists()
            }
        }
    }
    suspend fun hasLocalLyrics(id: String): Boolean = withContext(Dispatchers.IO) {
        if (!safeStorageId.matches(id)) return@withContext false
        if (local(id).isFile) return@withContext true
        val isYouTube = id.matches(Regex("[A-Za-z0-9_-]{11}"))
        if (isYouTube) {
            val hasDesktop = File(desktopFolder, id).listFiles().orEmpty()
                .any { it.name.matches(Regex("[a-f0-9]{64}\\.json")) && it.length() in 1..6_000_000 }
            if (hasDesktop || bundled.forTrack(id).isNotEmpty()) return@withContext true
        }
        false
    }

    suspend fun prefetchForOffline(track: Track, gateway: YouTubeGateway): Boolean = withContext(Dispatchers.IO) {
        if (!safeStorageId.matches(track.id)) return@withContext false
        if (hasLocalLyrics(track.id)) return@withContext true
        runCatching {
            withTimeoutOrNull(10_000L) {
                discover(track, gateway, duration = 0, saveResult = true, offlineOnly = false) { _, _ -> }
            }
            hasLocalLyrics(track.id)
        }.getOrDefault(false)
    }

    suspend fun discover(track: Track, gateway: YouTubeGateway, duration: Int, saveResult: Boolean = true,
        awaitDuration: (suspend (Long) -> Int?)? = null,
        offlineOnly: Boolean = false,
        update: suspend (List<LyricsCandidate>, Map<String, String>) -> Unit) = withContext(Dispatchers.IO) {
        val candidates = linkedMapOf<String, LyricsCandidate>()
        val pausedSources = disabled.value
        val statuses = online.associateWith {
            when {
                offlineOnly -> "离线模式"
                it in pausedSources -> "已关闭自动查询"
                else -> "查询中"
            }
        }.toMutableMap()
        val lock = Mutex()
        suspend fun publish(name: String? = null, rows: List<LyricsCandidate> = emptyList(), status: String? = null) {
            lock.withLock {
                rows.forEach { row ->
                    val prior = candidates[row.key]
                    if (prior == null || !prior.pinned && row.quality <= prior.quality) candidates[row.key] = row
                }
                if (name != null && status != null) statuses[name] = status
                update(sorted(candidates.values), statuses.toMap())
            }
        }
        val cached = storageLock.withLock {
            val file = local(track.id)
            if (!file.exists()) null else runCatching {
                val row = Json.parseToJsonElement(file.readText()).jsonObject
                val raw = row.getValue("raw").jsonPrimitive.content
                val source = row["source"]?.jsonPrimitive?.contentOrNull ?: "本地歌词"
                val key = row["key"]?.jsonPrimitive?.contentOrNull ?: "saved"
                LyricsSources.candidate(key, raw, source)?.copy(pinned = row["pinned"]?.jsonPrimitive?.booleanOrNull == true)
            }.getOrNull()
        }
        val isYouTube = track.id.matches(Regex("[A-Za-z0-9_-]{11}"))
        val synced = if (!isYouTube) emptyList() else File(desktopFolder, track.id).listFiles().orEmpty()
            .filter { it.name.matches(Regex("[a-f0-9]{64}\\.json")) && it.length() in 1..6_000_000 }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { file ->
                runCatching {
                    val raw = file.readText()
                    val lyrics = DesktopLyrics.decode(Json.parseToJsonElement(raw).jsonObject, track.id) ?: return@runCatching null
                    LyricsCandidate("pc-cache:${file.nameWithoutExtension}", raw, lyrics)
                }.getOrNull()
            }
        val syncedKeys = synced.mapTo(hashSetOf()) { it.key }
        val offline = if (!isYouTube) emptyList() else bundled.forTrack(track.id).mapNotNull { entry ->
            val key = "pc-cache:${entry.fileName.substringBeforeLast('.')}"
            if (key in syncedKeys) return@mapNotNull null
            runCatching {
                val raw = bundled.read(entry)
                val lyrics = DesktopLyrics.decode(Json.parseToJsonElement(raw).jsonObject, track.id) ?: return@runCatching null
                LyricsCandidate(key, raw, lyrics)
            }.getOrNull()
        }
        val desktop = (synced + offline).distinctBy { it.lyrics }
        publish(rows = listOfNotNull(cached?.takeIf { it.pinned || it.service !in pausedSources }) + desktop)
        if (offlineOnly) return@withContext
        coroutineScope {
            val corrected = CompletableDeferred<JsonObject?>()
            suspend fun runSource(name: String, block: suspend () -> List<LyricsCandidate>) {
                if (name in pausedSources) return
                val started = System.nanoTime()
                fun elapsed() = (System.nanoTime() - started) / 1_000_000
                try {
                    val rows = block()
                    app.ytmdesk.android.core.Diagnostics.record("lyrics.source.complete", operation = name,
                        elapsedMs = elapsed(), count = rows.size)
                    publish(name, rows, if (rows.isEmpty()) "未找到" else "已找到 ${rows.size} 个版本")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    app.ytmdesk.android.core.Diagnostics.record("lyrics.source.failed", e, operation = name, elapsedMs = elapsed())
                    val status = when {
                        name == "Better Lyrics" && !sources.hasAuthorization() -> "需要在手机上验证"
                        e is LyricSourceHttpException && e.code in 401..403 -> "服务拒绝请求（HTTP ${e.code}）"
                        e is LyricSourceHttpException -> "查询失败（HTTP ${e.code}）"
                        else -> "查询失败，可重试"
                    }
                    publish(name, status = status)
                }
            }
            launch { runSource("LRCLIB") {
                val initial = sources.lrclib(track, duration)
                if (initial.any { it.lyrics.synced }) initial
                else {
                    if (initial.isNotEmpty()) publish("LRCLIB", initial, "正在查找同步版")
                    val metadata = withTimeoutOrNull(4000) { corrected.await() }
                    val title = (metadata?.get("song") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it.length <= 250 } ?: track.title
                    val artist = (metadata?.get("artist") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it.length <= 180 } ?: track.artist
                    val length = (metadata?.get("duration") as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 1.0..3600.0 }?.toInt() ?: duration
                    if (title != track.title || artist != track.artist || length != duration) {
                        (initial + sources.lrclib(track.copy(title = title, artist = artist), length)).distinctBy { it.key }
                    } else initial
                }
            } }
            launch { runSource("Unison") {
                sources.unison(track, duration) { incoming -> publish("Unison", incoming, "正在获取更多版本") }
            } }
            launch {
                if (!isYouTube) { publish("Limusic", status = "仅在线曲目可用"); return@launch }
                runSource("Limusic") { listOfNotNull(sources.limusic(track)) }
            }
            launch { runSource("AMLL TTML") { listOfNotNull(sources.amllTtml(track)) } }
            launch { runSource("酷狗 KRC") { listOfNotNull(sources.kugouKrc(track, duration)) } }
            launch { runSource("LyricsPlus") { listOfNotNull(sources.lyricsPlus(track, duration)) } }
            launch { runSource("Boidu") { listOfNotNull(sources.boidu(track, duration)) } }
            launch {
                if (!isYouTube) { publish("YouTube Music", status = "仅在线曲目可用"); return@launch }
                runSource("YouTube Music") { listOfNotNull(LyricsSources.candidate("youtube", gateway.nativeLyrics(track.id), "YouTube Music")) }
            }
            launch {
                if (!isYouTube) { publish("YouTube 字幕", status = "仅在线曲目可用"); return@launch }
                runSource("YouTube 字幕") {
                    gateway.captions(track.id).mapNotNull { (language, raw) ->
                        LyricsSources.candidate("captions:$language", raw, "YouTube 字幕 ($language)")
                    }
                }
            }
            launch {
                try {
                    runSource("Better Lyrics") { supervisorScope {
                        val public = async {
                            try {
                                val seconds = duration.takeIf { it > 0 } ?: awaitDuration?.invoke(1_500) ?: 0
                                val row = sources.publicBetter(track, seconds)
                                if (row != null) publish("Better Lyrics", listOf(row), "正在获取更多版本")
                                row
                            } catch (error: CancellationException) { throw error }
                            catch (error: Exception) {
                                app.ytmdesk.android.core.Diagnostics.record("lyrics.better.public_failed", error)
                                null
                            }
                        }
                        val rows = linkedMapOf<String, LyricsCandidate>()
                        val unifiedFailure = try {
                            fetchBetterWhenDurationReady(duration, awaitDuration) { seconds ->
                            try {
                                sources.better(track, seconds, { corrected.complete(it) }) { incoming ->
                                    incoming.forEach { row ->
                                        if (row.quality <= (rows[row.key]?.quality ?: Int.MAX_VALUE)) rows[row.key] = row
                                    }
                                    publish("Better Lyrics", incoming, "正在获取更多版本")
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                if (rows.isEmpty()) throw error
                                app.ytmdesk.android.core.Diagnostics.record("lyrics.better.partial", error)
                            }
                            rows.values.any { it.quality == 0 }
                            }
                            null
                        } catch (error: CancellationException) { throw error }
                        catch (error: Exception) {
                            app.ytmdesk.android.core.Diagnostics.record("lyrics.better.unified_failed", error)
                            error
                        }
                        public.await()?.let { row -> rows[row.key] = row }
                        if (rows.isEmpty() && unifiedFailure != null) throw unifiedFailure
                        rows.values.toList()
                    } }
                } finally { corrected.complete(null) }
            }
        }
        val best = sorted(candidates.values).firstOrNull()
        if (saveResult && best != null && cached?.pinned != true && best.service != "电脑缓存") {
            save(track.id, best.raw, best.lyrics.source, false, best.key, track)
        }
    }
    internal enum class BatchSave { SAVED, DUPLICATE, PINNED }

    internal suspend fun importBatchEntry(track: Track, raw: String): BatchSave = withContext(Dispatchers.IO) {
        storageLock.withLock {
            val existing = readLocalRecord(track.id)
            when {
                (existing?.get("raw") as? JsonPrimitive)?.contentOrNull == raw -> BatchSave.DUPLICATE
                (existing?.get("pinned") as? JsonPrimitive)?.booleanOrNull == true -> BatchSave.PINNED
                else -> {
                    writeLocalRecord(track.id, raw, "导入歌词", true, "saved", track)
                    BatchSave.SAVED
                }
            }
        }
    }

    suspend fun save(id: String, raw: String, source: String = "导入歌词", pinned: Boolean = true, key: String = "saved",
        track: Track? = null): Boolean = withContext(Dispatchers.IO) {
        require(raw.toByteArray().size <= 2_000_000) { "歌词文件过大" }
        storageLock.withLock {
            if (!pinned && (readLocalRecord(id)?.get("pinned") as? JsonPrimitive)?.booleanOrNull == true) return@withLock false
            writeLocalRecord(id, raw, source, pinned, key, track)
            true
        }
    }

    private fun readLocalRecord(id: String): JsonObject? {
        val file = local(id)
        return if (file.exists()) runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() else null
    }

    private fun writeLocalRecord(id: String, raw: String, source: String, pinned: Boolean, key: String, track: Track?) {
        val data = buildJsonObject {
            put("raw", raw); put("source", source); put("pinned", pinned); put("key", key)
            if (track != null) { put("title", track.title); put("artist", track.artist) }
        }.toString()
        val atomic = android.util.AtomicFile(local(id))
        val output = atomic.startWrite()
        try { output.write(data.toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
        catch (e: Exception) { atomic.failWrite(output); throw e }
    }
    suspend fun unpin(id: String) = withContext(Dispatchers.IO) {
        storageLock.withLock {
            val file = local(id)
            if (!file.exists()) return@withLock
            val row = Json.parseToJsonElement(file.readText()).jsonObject.toMutableMap()
            row["pinned"] = JsonPrimitive(false)
            val atomic = android.util.AtomicFile(file)
            val output = atomic.startWrite()
            try { output.write(JsonObject(row).toString().toByteArray()); atomic.finishWrite(output) }
            catch (e: Exception) { atomic.failWrite(output); throw e }
        }
    }
    private fun priority(key: String) = when {
        key.startsWith("pc-cache:") -> -1
        key.startsWith("golyrics:") || key == "better:public" -> 0
        key.startsWith("amll:") -> 0
        key.startsWith("unison:") -> 1
        key.startsWith("limusic:") -> 1
        key.startsWith("kugou-krc:") -> 2
        key.startsWith("lyricsplus:") -> 2
        key.startsWith("binimum:") -> 2
        key.startsWith("qq:") -> 3
        key.startsWith("musixmatch:") -> 4
        key.startsWith("boidu:") -> 4
        key.startsWith("kugou:") -> 5
        key.startsWith("lrclib:") || key.startsWith("better:lrclib:") -> 6
        key.startsWith("captions:") -> 7
        key == "saved" -> 7
        else -> 8
    }
}

internal suspend fun fetchBetterWhenDurationReady(
    duration: Int,
    awaitDuration: (suspend (Long) -> Int?)?,
    fetch: suspend (Int) -> Boolean,
) {
    val first = duration.takeIf { it > 0 } ?: awaitDuration?.invoke(2_000) ?: 0
    val badDuration = try {
        if (fetch(first) || first > 0 || awaitDuration == null) return
        null
    } catch (error: LyricSourceHttpException) {
        if (first > 0 || awaitDuration == null || error.code != 400) throw error
        error
    }
    val resolved = awaitDuration.invoke(5_000)
    if (resolved != null && resolved > 0) {
        app.ytmdesk.android.core.Diagnostics.record("lyrics.better.duration_retry")
        fetch(resolved)
    } else if (badDuration != null) throw badDuration
}

internal fun mergeDiscoveredLyrics(
    previous: List<LyricsCandidate>,
    discovered: List<LyricsCandidate>,
    disabled: Set<String>,
    selected: String?,
): List<LyricsCandidate> {
    val available = linkedMapOf<String, LyricsCandidate>()
    for (row in previous + discovered) {
        if (row.key != selected && (row.pinned || row.service in disabled)) continue
        val prior = available[row.key]
        if (prior == null || row.quality <= prior.quality) available[row.key] = row
    }
    return available.values.toList()
}
