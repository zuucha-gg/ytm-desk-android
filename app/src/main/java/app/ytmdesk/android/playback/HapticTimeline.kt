package app.ytmdesk.android.playback

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.abs

internal data class TimedPulse(val timeMs: Long, val pulse: BeatPulse)

internal fun refineHapticTimeline(onsets: List<TimedPulse>): List<TimedPulse> {
    val kicks = onsets.filter { it.pulse.kind == PulseKind.Kick }.map { it.timeMs }
    val result = ArrayList<TimedPulse>(onsets.size)
    var nextKick = 0
    for ((index, onset) in onsets.withIndex()) {
        while (nextKick < kicks.size && kicks[nextKick] <= onset.timeMs) nextKick++
        val next = onsets.getOrNull(index + 1)
        val previous = result.lastOrNull()
        if (onset.pulse.kind == PulseKind.Groove) {
            if (next != null && next.timeMs - onset.timeMs < 85) continue
            val prior = onsets.getOrNull(index - 1)
            if (prior != null && onset.timeMs - prior.timeMs < prior.pulse.bodyMs + 10) continue
        }
        var time = onset.timeMs
        // Tighten weak accents only when the surrounding kick intervals agree.
        if ((onset.pulse.kind == PulseKind.Snare || onset.pulse.kind == PulseKind.Tick) && nextKick in 2 until kicks.lastIndex) {
            val start = kicks[nextKick - 1]
            val period = kicks[nextKick] - start
            if (period in 280..850 &&
                abs(start - kicks[nextKick - 2] - period) <= 45 &&
                abs(kicks[nextKick + 1] - kicks[nextKick] - period) <= 45) {
                val half = start + period / 2
                if (abs(onset.timeMs - half) in 1..30 &&
                    (previous == null || half - previous.timeMs >= 65) &&
                    (next == null || next.timeMs - half >= 65)) time = half
            }
        }
        val room = next?.let { (it.timeMs - time - 8).coerceAtLeast(0) } ?: Long.MAX_VALUE
        val length = minOf(onset.pulse.bodyMs.toLong(), room).toInt().takeIf { it >= 24 } ?: 0
        if (length > 0 || onset.pulse.intensity > 0) {
            result += TimedPulse(time, onset.pulse.copy(bodyMs = length))
        }
    }
    return result
}

internal suspend fun analyzeHapticTimeline(file: File): List<TimedPulse>? {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        val limitUs = 20 * 60 * 1_000_000L
        if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > limitUs) return null
        extractor.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val hits = ArrayList<TimedPulse>()
            var inputEnded = false
            var outputEnded = false
            var analyzer: PcmBeatAnalyzer? = null
            val context = currentCoroutineContext()
            while (!outputEnded) {
                context.ensureActive()
                var sentSamples = 0
                while (!inputEnded && sentSamples < 12) {
                    val input = codec.dequeueInputBuffer(0)
                    if (input < 0) break
                    val bytes = checkNotNull(codec.getInputBuffer(input))
                    bytes.clear()
                    val count = extractor.readSampleData(bytes, 0)
                    inputEnded = count < 0
                    codec.queueInputBuffer(input, 0, count.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0),
                        if (inputEnded) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (!inputEnded) extractor.advance()
                    sentSamples++
                }
                val output = codec.dequeueOutputBuffer(info, if (sentSamples > 0) 0 else 2_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val pcm = codec.outputFormat
                    if (pcm.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        pcm.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) return null
                    val rate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val channels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (rate <= 0 || channels <= 0) return null
                    analyzer = PcmBeatAnalyzer(rate, channels)
                } else if (output >= 0) {
                    if (info.presentationTimeUs > limitUs || hits.size >= 18_000) return null
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        codec.getOutputBuffer(output)?.let { bytes ->
                            bytes.limit(info.offset + info.size)
                            bytes.position(info.offset)
                            analyzer?.analyze(bytes, info.presentationTimeUs) { timeUs, pulse ->
                                if (timeUs >= 0 && (hits.lastOrNull()?.timeMs ?: -1) < timeUs / 1000) {
                                    hits += TimedPulse(timeUs / 1000, pulse)
                                }
                            }
                        }
                    }
                    outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(output, false)
                }
            }
            return analyzer?.let { refineHapticTimeline(hits) }
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}
