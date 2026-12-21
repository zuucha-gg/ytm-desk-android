package app.ytmdesk.android.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.ytmdesk.android.DeskPreferences
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.catalog.YouTubeGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
internal class OfflineLibrary(private val context: Context, private val gateway: YouTubeGateway, adFilter: MusicAdFilter,
    private val preferences: DeskPreferences, private val playerCache: SimpleCache? = null) {
    private val internalFolder = File(context.filesDir, "offline")
    private val coversFolder = File(context.filesDir, "offline_covers")
    private val externalFolders by lazy {
        context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC).filterNotNull().map { File(it, "offline") }
    }

    fun supportsExternalStorage(): Boolean = externalFolders.isNotEmpty()

    private fun folders() = listOf(internalFolder) + externalFolders
    private fun entries() = folders().flatMap { it.listFiles().orEmpty().toList() }
    private val smartHistory = context.getSharedPreferences("smart-downloads", Context.MODE_PRIVATE)
    private val revisions = MutableStateFlow(0)
    val changes = revisions.asStateFlow()
    private val http = OkHttpClient.Builder()
        .proxySelector(app.ytmdesk.android.core.ProxyConfig.selector)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .filterMusicAds(adFilter)
        .build()
    private val lock = Mutex()
    private val validId = Regex("[A-Za-z0-9_-]{11}")

    fun audio(id: String): File? = id.takeIf(validId::matches)?.let {
        folders().firstNotNullOfOrNull { folder -> audioFile(File(folder, id)) }
    }

    fun coverFile(id: String): File? = id.takeIf(validId::matches)?.let { safeId ->
        File(coversFolder, "$safeId.jpg").takeIf { it.isFile && it.length() > 0L }
    }

    suspend fun cacheCover(track: Track): Boolean = withContext(Dispatchers.IO) {
        if (!validId.matches(track.id)) return@withContext false
        val target = File(coversFolder, "${track.id}.jpg")
        if (target.isFile && target.length() > 0L) return@withContext true
        val url = track.artwork.trim()
        if (!url.startsWith("https://")) return@withContext false
        runCatching {
            if (!coversFolder.exists()) coversFolder.mkdirs()
            val tmp = File(coversFolder, "${track.id}.jpg.part")
            try {
                val req = Request.Builder().url(url).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching false
                    val body = resp.body ?: return@runCatching false
                    val maxBytes = 5L * 1024 * 1024
                    var total = 0L
                    tmp.outputStream().buffered().use { out ->
                        val buf = ByteArray(16 * 1024)
                        body.byteStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > maxBytes) return@runCatching false
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    if (total < 128L) return@runCatching false
                }
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }.getOrDefault(false)
    }
    private fun audioFile(entry: File) =
        File(entry, "audio").takeIf { it.isFile && File(entry, "track.json").isFile }

    suspend fun tracks(): List<Track> = withContext(Dispatchers.IO) {
        entries().sortedByDescending { it.lastModified() }.mapNotNull { entry ->
            val id = entry.name
            if (!validId.matches(id) || audioFile(entry) == null) return@mapNotNull null
            runCatching {
                val row = JSONObject(File(entry, "track.json").readText())
                Track(id, row.getString("title"), row.optString("artist"), row.optString("artwork"))
            }.getOrNull()
        }.distinctBy(Track::id)
    }

    suspend fun save(track: Track, automatic: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        require(validId.matches(track.id))
        if (preferences.state.value.wifiOnlyDownloads) {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            val unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
            if (!unmetered) throw IOException("已开启仅在 Wi-Fi 下下载")
        }
        lock.withLock {
            if (audio(track.id) != null) {
                cacheCover(track)
                return@withLock false
            }
            val existing = entries()
            if (automatic && (smartHistory.getBoolean(track.id, false) ||
                    existing.count { File(it, "smart").isFile && audioFile(it) != null } >= SmartDownloads.MAX_TRACKS))
                return@withLock false
            val folder = if (preferences.state.value.externalDownloads) {
                checkNotNull(externalFolders.lastOrNull()) { "下载存储空间不可用" }
            } else internalFolder
            if (!folder.exists()) folder.mkdirs()
            val maxBytes = 250L * 1024 * 1024
            val usedBytes = existing.sumOf { audioFile(it)?.length() ?: 0L }
            val maxLibraryBytes = 16L * 1024 * 1024 * 1024
            val freeDiskReserve = (folder.usableSpace - 256L * 1024 * 1024).coerceAtLeast(0L)
            val available = minOf((maxLibraryBytes - usedBytes).coerceAtLeast(0L), freeDiskReserve)
            val limit = minOf(maxBytes, available)
            check(limit > 512L * 1024) { "存储空间不足或离线曲库已满" }
            val entry = File(folder, track.id)
            val temporary = File(entry, "audio.part")
            try {
                val cachedLen = playerCache?.let { ContentMetadata.getContentLength(it.getContentMetadata(track.id)) } ?: C.LENGTH_UNSET.toLong()
                val copiedFromCache = if (playerCache != null && cachedLen > 0L && cachedLen <= limit &&
                    playerCache.isCached(track.id, 0L, cachedLen)
                ) {
                    runCatching {
                        val cacheSource = CacheDataSource.Factory()
                            .setCache(playerCache)
                            .setUpstreamDataSourceFactory(null)
                            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)
                            .createDataSource()
                        check(entry.isDirectory || entry.mkdirs())
                        var copied = 0L
                        cacheSource.open(
                            DataSpec.Builder()
                                .setUri("https://cache.local/${track.id}".toUri())
                                .setKey(track.id)
                                .setPosition(0L)
                                .setLength(cachedLen)
                                .build(),
                        )
                        try {
                            temporary.outputStream().buffered().use { output ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = cacheSource.read(buffer, 0, buffer.size)
                                    if (n == C.RESULT_END_OF_INPUT) break
                                    copied += n
                                    check(copied <= limit)
                                    output.write(buffer, 0, n)
                                }
                            }
                        } finally {
                            cacheSource.close()
                        }
                        copied == cachedLen
                    }.getOrDefault(false)
                } else false

                if (!copiedFromCache) {
                    val preferredQuality = preferences.state.value.downloadQuality.sourceQuality
                    val qualityOrder = listOf(preferredQuality, preferredQuality, DownloadQuality.Automatic.sourceQuality)
                    var lastError: Exception? = null
                    var downloaded = false
                    for ((attempt, quality) in qualityOrder.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        if (attempt > 0) delay(700L * attempt)
                        try {
                            val stream = app.ytmdesk.android.core.NetworkQualityTracker.retryTransient(
                                maxRetries = 2,
                                baseDelayMs = 600L,
                            ) {
                                gateway.stream(
                                    id = track.id,
                                    allowBoundedRange = true,
                                    audioQuality = quality,
                                    allowHls = false,
                                )
                            }
                            if (stream.sabrBootstrap != null || !stream.audioUrl.startsWith("https://") ||
                                stream.audioUrl.contains(".m3u8", ignoreCase = true)
                            ) {
                                throw IOException("获取到不兼容的流媒体格式，准备重试")
                            }
                            check(entry.isDirectory || entry.mkdirs())
                            val cleanUrl = withoutRangeParam(stream.audioUrl)
                            val baseHeaders = stream.headers.filterKeys { !it.equals("Range", true) }
                            downloadStreamResilient(
                                url = cleanUrl,
                                headers = baseHeaders,
                                hintLength = stream.contentLengthBytes,
                                limit = limit,
                                dest = temporary,
                            )
                            downloaded = true
                            break
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            lastError = error
                            temporary.delete()
                            app.ytmdesk.android.core.Diagnostics.record("offline.save.retry_${attempt + 1}", error)
                        }
                    }
                    if (!downloaded) {
                        throw lastError ?: IOException("音频流下载失败")
                    }
                }
                File(entry, "track.json").writeText(JSONObject().put("title", track.title)
                    .put("artist", track.artist).put("artwork", track.artwork).toString())
                if (automatic) File(entry, "smart").writeText("1")
                check(temporary.renameTo(File(entry, "audio")))
                cacheCover(track)
                revisions.update { it + 1 }
                true
            } finally {
                temporary.delete()
                if (!File(entry, "audio").exists()) File(entry, "smart").delete()
            }
        }
    }

    private suspend fun downloadStreamResilient(
        url: String,
        headers: Map<String, String>,
        hintLength: Long?,
        limit: Long,
        dest: File,
    ) {
        val chunkSize = 2L * 1024 * 1024 // 2 MiB chunks avoid googlevideo throttling & allow clean retries
        var totalExpected: Long? = hintLength?.takeIf { it > 0L }
        if (totalExpected != null && totalExpected > limit) {
            throw IOException("音频文件超过单曲容量限制")
        }
        var written = 0L
        java.io.RandomAccessFile(dest, "rw").use { raf ->
            raf.setLength(0L)
            val buffer = ByteArray(32 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                if (totalExpected != null && written >= totalExpected) break
                val rangeEnd = if (totalExpected != null) {
                    minOf(written + chunkSize - 1L, totalExpected - 1L)
                } else {
                    written + chunkSize - 1L
                }
                var chunkDone = false
                var chunkErr: Exception? = null
                for (chunkTry in 0 until 3) {
                    currentCoroutineContext().ensureActive()
                    if (chunkTry > 0) delay(400L * chunkTry)
                    try {
                        val reqBuilder = Request.Builder().url(url)
                        for ((k, v) in headers) reqBuilder.header(k, v)
                        reqBuilder.header("Range", "bytes=$written-$rangeEnd")
                        http.newCall(reqBuilder.build()).execute().use { resp ->
                            if (resp.code == 416) {
                                // Requested range not satisfiable => already at EOF if we have valid audio data
                                if (written > 4096L) {
                                    totalExpected = written
                                    chunkDone = true
                                    return@use
                                }
                                throw IOException("HTTP 416")
                            }
                            if (resp.code != 200 && resp.code != 206) {
                                throw IOException("HTTP ${resp.code}")
                            }
                            val body = resp.body ?: throw IOException("Empty response body")
                            if (resp.code == 206) {
                                val parsedTotal = totalFromContentRange(resp.header("Content-Range"))
                                if (parsedTotal != null && parsedTotal > 0L) {
                                    totalExpected = parsedTotal
                                    if (parsedTotal > limit) throw IOException("音频文件超过存储空间限制")
                                }
                            } else {
                                // Server returned full 200 OK instead of partial range: rewind and stream full file
                                raf.seek(0L)
                                raf.setLength(0L)
                                written = 0L
                                val cl = body.contentLength()
                                if (cl > 0L) {
                                    totalExpected = cl
                                    if (cl > limit) throw IOException("音频文件超过存储空间限制")
                                }
                            }
                            val startPos = written
                            raf.seek(startPos)
                            var chunkWritten = 0L
                            body.byteStream().use { input ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    if (n == 0) continue
                                    if (startPos + chunkWritten + n > limit) {
                                        throw IOException("超出离线曲库空间限制")
                                    }
                                    raf.write(buffer, 0, n)
                                    chunkWritten += n
                                }
                            }
                            if (chunkWritten == 0L) {
                                val expNow = totalExpected
                                if (written > 4096L && (expNow == null || written >= expNow)) {
                                    totalExpected = written
                                    chunkDone = true
                                    return@use
                                }
                                throw IOException("分片返回空数据")
                            }
                            written = startPos + chunkWritten
                            if (resp.code == 200) {
                                totalExpected = written
                            }
                            chunkDone = true
                        }
                        if (chunkDone) break
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        chunkErr = e
                        // 403/404/410 means URL expired or forbidden -> break immediately so outer loop refreshes URL
                        val msg = e.message.orEmpty()
                        if (msg.contains("HTTP 403") || msg.contains("HTTP 404") || msg.contains("HTTP 410")) {
                            throw e
                        }
                    }
                }
                if (!chunkDone) {
                    throw chunkErr ?: IOException("分片下载超时")
                }
            }
        }
        check(written > 4096L) { "下载文件无效（大小异常）" }
        if (totalExpected != null && written < totalExpected - 1024L) {
            throw IOException("下载不完整 ($written / $totalExpected)")
        }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        require(validId.matches(id))
        lock.withLock {
            for (folder in folders()) {
                val entry = File(folder, id)
                val file = File(entry, "audio")
                if (file.exists()) {
                    if (!file.delete()) throw IOException("Unable to remove audio")
                    smartHistory.edit().putBoolean(id, true).apply()
                }
                File(entry, "smart").delete()
                File(entry, "track.json").delete()
                entry.delete()
            }
            File(coversFolder, "$id.jpg").delete()
            revisions.update { it + 1 }
        }
    }

    internal data class StorageBreakdown(
        val audioBytes: Long,
        val lyricsBytes: Long,
        val imageCacheBytes: Long,
    ) {
        val totalBytes: Long get() = audioBytes + lyricsBytes + imageCacheBytes
    }

    fun storageBreakdown(): StorageBreakdown {
        fun dirSize(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter(File::isFile).sumOf { it.length() }
        val audio = folders().sumOf(::dirSize)
        val lyrics = dirSize(File(context.filesDir, "lyrics")) + dirSize(File(context.filesDir, "pc-lyrics"))
        val image = dirSize(context.cacheDir) + dirSize(coversFolder)
        return StorageBreakdown(audio, lyrics, image)
    }

    suspend fun clearAllAudio(): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            var count = 0
            for (folder in folders()) {
                for (entry in folder.listFiles().orEmpty()) {
                    if (File(entry, "audio").exists()) count++
                    entry.deleteRecursively()
                }
            }
            coversFolder.listFiles().orEmpty().forEach { it.delete() }
            revisions.update { it + 1 }
            count
        }
    }

    suspend fun clearLyricsCache(): Int = withContext(Dispatchers.IO) {
        var removed = 0
        for (sub in listOf("lyrics", "pc-lyrics")) {
            val dir = File(context.filesDir, sub)
            for (child in dir.listFiles().orEmpty()) {
                if (child.deleteRecursively()) removed++
            }
        }
        removed
    }

    suspend fun clearImageCache(): Long = withContext(Dispatchers.IO) {
        val before = context.cacheDir.walkTopDown().filter(File::isFile).sumOf { it.length() }
        playerCache?.let { cache ->
            cache.keys.toList().forEach { key -> runCatching { cache.removeResource(key) } }
        }
        for (child in context.cacheDir.listFiles().orEmpty()) {
            if (child.name != "media-cache") child.deleteRecursively()
        }
        before
    }

}
