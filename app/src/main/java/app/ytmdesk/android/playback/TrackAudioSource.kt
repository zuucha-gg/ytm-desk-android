package app.ytmdesk.android.playback

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import app.ytmdesk.android.core.Diagnostics
import com.metrolist.innertubex.extraction.ExtractedStream
import java.io.File
import java.io.IOException

internal class StreamResolutionException(cause: Throwable? = null) : IOException("Audio stream unavailable", cause)

internal class LiveStreamDetectedException(
    val videoId: String,
    val hlsUrl: String,
) : IOException("Live stream $videoId requires HLS")

internal fun isHlsStream(stream: ExtractedStream): Boolean =
    stream.audioUrl.contains(".m3u8", ignoreCase = true) ||
        stream.mimeType?.contains("mpegurl", ignoreCase = true) == true

@UnstableApi
internal class TrackAudioSource(
    private val fileSource: DataSource,
    private val cacheSource: DataSource,
    private val playerCache: Cache,
    private val offline: (String) -> File?,
    private val localUri: (String) -> Uri? = { null },
    private val resolve: (String, Boolean) -> ExtractedStream,
    private val resolved: (String?) -> Unit = {},
    private val onLiveDetected: (String, String) -> Unit = { _, _ -> },
    private val isOffline: () -> Boolean = { false },
) : DataSource {
    private var activeDelegate: DataSource? = null
    private var request: DataSpec? = null
    private var id = ""
    private var stream: ExtractedStream? = null
    private var refreshed = false

    override fun addTransferListener(transferListener: TransferListener) {
        fileSource.addTransferListener(transferListener)
        cacheSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        require(dataSpec.uri.scheme == "ytmdesk")
        id = dataSpec.uri.lastPathSegment ?: throw StreamResolutionException()
        resolved(null)

        localUri(id)?.let { uri ->
            resolved(id)
            activeDelegate = fileSource
            return fileSource.open(dataSpec.withUri(uri))
        }
        val file = offline(id)
        if (file != null) {
            resolved(id)
            activeDelegate = fileSource
            return fileSource.open(dataSpec.withUri(Uri.fromFile(file)))
        }

        request = dataSpec
        refreshed = false

        val cachedLen = ContentMetadata.getContentLength(playerCache.getContentMetadata(id))
        if (cachedLen > 0L && dataSpec.position < cachedLen) {
            val need = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, cachedLen - dataSpec.position)
            } else {
                cachedLen - dataSpec.position
            }
            if (need > 0L && playerCache.isCached(id, dataSpec.position, need)) {
                val cachedSpec = dataSpec.buildUpon()
                    .setUri("https://cache.local/$id".toUri())
                    .setKey(id)
                    .build()
                runCatching {
                    activeDelegate = cacheSource
                    resolved(id)
                    return cacheSource.open(cachedSpec)
                }.onFailure {
                    runCatching { cacheSource.close() }
                }
            }
        }

        if (isOffline()) {
            throw StreamResolutionException(IOException("Offline mode"))
        }

        val selected = resolve(id, false)
        stream = selected
        if (selected.sabrBootstrap != null) throw StreamResolutionException()
        if (isHlsStream(selected)) {
            onLiveDetected(id, selected.audioUrl)
            throw LiveStreamDetectedException(id, selected.audioUrl)
        }
        resolved(id)
        activeDelegate = cacheSource
        return openCachedHttp(dataSpec)
    }

    private fun openCachedHttp(spec: DataSpec): Long {
        fun buildSpec(): DataSpec {
            val selected = checkNotNull(stream)
            if (selected.sabrBootstrap != null) throw StreamResolutionException()
            val headers = (spec.httpRequestHeaders + selected.headers).filterKeys { !it.equals("Range", true) }
            return spec.buildUpon()
                .setUri(selected.audioUrl.toUri())
                .setKey(id)
                .setHttpRequestHeaders(headers)
                .build()
        }
        try {
            return cacheSource.open(buildSpec())
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            if (refreshed || e.responseCode !in setOf(401, 403, 404, 410)) throw e
            refreshed = true
            cacheSource.close()
            Diagnostics.record("playback.stream.refresh")
            val previous = checkNotNull(stream)
            val next = resolve(id, true)
            if (isHlsStream(next)) {
                onLiveDetected(id, next.audioUrl)
                throw LiveStreamDetectedException(id, next.audioUrl)
            }
            if (spec.position > 0 && next.itag != previous.itag) {
                throw StreamResolutionException()
            }
            stream = next
            return cacheSource.open(buildSpec())
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        activeDelegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = activeDelegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeDelegate?.responseHeaders ?: emptyMap()

    override fun close() {
        val delegate = activeDelegate
        activeDelegate = null
        request = null
        stream = null
        delegate?.close()
    }
}

internal fun availableBytes(requested: Long, total: Long?, from: Long): Long {
    if (total == null) return requested
    val available = (total - from).coerceAtLeast(0)
    return if (requested < 0) available else minOf(requested, available)
}

internal data class AudioByteRange(val first: Long, val count: Long, val total: Long?) {
    companion object {
        private val pattern = Regex("bytes (\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
        fun parse(header: String?): AudioByteRange? {
            val match = header?.let(pattern::matchEntire) ?: return null
            val (start, end, size) = match.destructured
            val first = start.toLongOrNull() ?: return null
            val last = end.toLongOrNull() ?: return null
            val total = if (size == "*") null else size.toLongOrNull() ?: return null
            if (last < first || last == Long.MAX_VALUE || (total != null && last >= total)) return null
            return AudioByteRange(first, last - first + 1, total)
        }
    }
}
