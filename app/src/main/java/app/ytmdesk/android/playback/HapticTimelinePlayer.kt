package app.ytmdesk.android.playback

import androidx.media3.common.Player
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Owns one analysis job and one playback job, both tied to the playback service. */
internal class HapticTimelinePlayer(
    private val player: Player,
    private val scope: CoroutineScope,
    private val onModeChanged: (Boolean) -> Unit,
    private val emit: (BeatPulse) -> Unit,
) {
    private data class AudioFile(val file: File, val size: Long, val modified: Long)
    private val cache = object : LinkedHashMap<AudioFile, List<TimedPulse>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<AudioFile, List<TimedPulse>>) = size > 8
    }
    private var selected: AudioFile? = null
    private var timeline: List<TimedPulse>? = null
    private var analysis: Job? = null
    private var playback: Job? = null

    fun select(file: File?) {
        val key = file?.let { AudioFile(it, it.length(), it.lastModified()) }
        if (key == selected) return
        selected = key
        analysis?.cancel()
        playback?.cancel()
        setTimeline(null)
        if (key == null) return
        cache[key]?.let {
            setTimeline(it)
            return
        }
        analysis = scope.launch {
            val result = withTimeoutOrNull(45_000) {
                withContext(Dispatchers.IO) {
                    try {
                        analyzeHapticTimeline(key.file)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Diagnostics.record("playback.haptics.timeline_analysis_failed", error)
                        null
                    }
                }
            }
            if (selected != key) return@launch
            if (result != null) cache[key] = result
            Diagnostics.record(if (result == null) "playback.haptics.timeline_unavailable" else "playback.haptics.timeline_ready")
            setTimeline(result)
        }
    }

    private fun setTimeline(value: List<TimedPulse>?) {
        val wasActive = timeline != null
        timeline = value
        if (wasActive != (value != null)) onModeChanged(value != null)
        reschedule(if (value != null && !wasActive) 55 else 0)
    }

    fun reschedule(skipMs: Long = 0) {
        playback?.cancel()
        val events = timeline ?: return
        if (!player.isPlaying || events.isEmpty()) return
        playback = scope.launch {
            val start = events.binarySearchBy(player.currentPosition + skipMs) { it.timeMs }
            val first = if (start >= 0) start else -start - 1
            for (index in first until events.size) {
                val event = events[index]
                while (player.isPlaying) {
                    val remaining = event.timeMs - player.currentPosition
                    if (remaining <= 8) {
                        if (remaining >= -85 && player.volume > 0f) emit(event.pulse)
                        break
                    }
                    delay(((remaining - 8) / player.playbackParameters.speed).toLong().coerceIn(5, 1000))
                }
                if (!player.isPlaying) break
            }
        }
    }
}
