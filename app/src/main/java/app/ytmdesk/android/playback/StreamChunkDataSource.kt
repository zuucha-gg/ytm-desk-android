package app.ytmdesk.android.playback

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import kotlin.math.min

/**
 * Fetches upstream audio in 4 MiB bounded HTTP ranges while stripping any pre-baked `&range=` query
 * parameter, avoiding googlevideo whole-file throttling during both streaming and cache writes.
 */
@UnstableApi
internal class StreamChunkDataSource(
    private val upstream: DataSource,
) : DataSource {
    private var spec: DataSpec? = null
    private var position = 0L
    private var end = C.LENGTH_UNSET.toLong()
    private var chunkLeft = 0L

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val clean = dataSpec.withUri(withoutRangeParam(dataSpec.uri.toString()).toUri())
        spec = clean
        position = clean.position
        end = if (clean.length != C.LENGTH_UNSET.toLong()) clean.position + clean.length else C.LENGTH_UNSET.toLong()
        val opened = openChunk()
        if (end == C.LENGTH_UNSET.toLong()) {
            val contentRange = upstream.responseHeaders.entries
                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
            end = totalFromContentRange(contentRange) ?: run {
                chunkLeft = Long.MAX_VALUE
                return opened
            }
        }
        return end - clean.position
    }

    private fun openChunk(): Long {
        val length = if (end == C.LENGTH_UNSET.toLong()) CHUNK_BYTES else min(CHUNK_BYTES, end - position)
        val opened = upstream.open(spec!!.buildUpon().setPosition(position).setLength(length).build())
        chunkLeft = if (opened == C.LENGTH_UNSET.toLong()) length else opened
        return opened
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (end != C.LENGTH_UNSET.toLong() && position >= end) return C.RESULT_END_OF_INPUT
        if (chunkLeft == 0L) {
            upstream.close()
            openChunk()
        }
        val read = upstream.read(buffer, offset, min(length.toLong(), chunkLeft).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            if (end != C.LENGTH_UNSET.toLong() && position < end) {
                throw IOException("Range ended early at $position of $end")
            }
            return C.RESULT_END_OF_INPUT
        }
        position += read
        chunkLeft -= read
        return read
    }

    override fun getUri() = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        spec = null
        upstream.close()
    }

    class Factory(
        private val upstream: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = StreamChunkDataSource(upstream.createDataSource())
    }

    companion object {
        const val CHUNK_BYTES = 4L * 1024 * 1024
    }
}

private val RANGE_QUERY_PARAM = Regex("([?&])range=\\d+-\\d*(&?)")

internal fun withoutRangeParam(url: String): String =
    RANGE_QUERY_PARAM.replace(url) { m -> if (m.groupValues[2].isNotEmpty()) m.groupValues[1] else "" }

internal fun totalFromContentRange(value: String?): Long? =
    value?.substringAfterLast('/', "")?.toLongOrNull()
