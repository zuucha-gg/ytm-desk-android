package app.ytmdesk.android.playback

import androidx.media3.common.Player
import app.ytmdesk.android.core.readLimited
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.abs

data class AudioQuality(
    val trackId: String,
    val codec: String?,
    val bitrate: Int,
    val sampleRate: Int,
    val channels: Int,
    val container: String? = null,
    val averageBitrate: Int = 0,
    val itag: Int = 0,
    val contentLength: Long = 0L,
) {
    fun description() = listOfNotNull(
        codec?.removePrefix("audio/")?.takeIf { it.isNotBlank() },
        bitrate.takeIf { it > 0 }?.let { "${(it + 500) / 1000} kbps" },
        sampleRate.takeIf { it > 0 }?.let { "${it / 1000.0} kHz" },
        channels.takeIf { it > 0 }?.let { "$it 声道" }
    ).joinToString(" · ")
}

internal class MusicSegments {
    private data class Segment(val start: Long, val end: Long, val duration: Long)
    private data class Cached(val until: Long, val segments: List<Segment>)
    private val cache = linkedMapOf<String, Cached>()
    private var pending: Job? = null
    private var pendingId: String? = null
    private var lastSkip = -3000L

    fun cancelLookup() { pending?.cancel() }

    fun update(scope: CoroutineScope, player: Player, id: String) {
        if (!id.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = cache[id]?.takeIf { it.until > now }
        if (cached == null) {
            if (pendingId == id && pending?.isActive == true) return
            pending?.cancel()
            pendingId = id
            pending = scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { lookup(id) }.getOrNull() }
                cache[id] = Cached(now + if (result == null) 300_000 else 1_800_000, result.orEmpty())
                if (cache.size > 100) cache.remove(cache.keys.first())
            }
            return
        }
        if (player.duration <= 0 || now - lastSkip < 2500) return
        val position = player.currentPosition
        val segment = cached.segments.firstOrNull {
            it.end <= player.duration && (it.duration == 0L || abs(it.duration - player.duration) <= 1000) &&
                position >= it.start && position < it.end - 150
        } ?: return
        lastSkip = now
        player.seekTo(segment.end)
    }

    private fun lookup(id: String): List<Segment> {
        val prefix = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(2).joinToString("") { "%02x".format(it.toInt() and 255) }
        val url = URL("https://sponsor.ajay.app/api/skipSegments/$prefix?categories=%5B%22music_offtopic%22%5D")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            if (connection.responseCode == 404) return emptyList()
            check(connection.responseCode == 200)
            val rows = JSONArray(connection.inputStream.use { it.readLimited(512_000).toString(Charsets.UTF_8) })
            val match = (0 until rows.length()).mapNotNull(rows::optJSONObject).firstOrNull { it.optString("videoID") == id }
            val segments = match?.optJSONArray("segments") ?: return emptyList()
            return (0 until segments.length().coerceAtMost(1000)).mapNotNull { index ->
                val row = segments.optJSONObject(index) ?: return@mapNotNull null
                if (row.optString("category") != "music_offtopic" || row.optString("actionType") != "skip") return@mapNotNull null
                val interval = row.optJSONArray("segment") ?: return@mapNotNull null
                val start = interval.optDouble(0)
                val end = interval.optDouble(1)
                if (start < 0 || !(end > start) || end > 86400) return@mapNotNull null
                Segment((start * 1000).toLong(), (end * 1000).toLong(), (row.optDouble("videoDuration", 0.0) * 1000).toLong())
            }
        } finally { connection.disconnect() }
    }
}
