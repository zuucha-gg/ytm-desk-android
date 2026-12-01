package app.ytmdesk.android.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/** Observes PCM without changing the buffer passed to Media3. */
@UnstableApi
internal class BeatAudioSink(
    downstream: AudioSink,
    private val enabled: () -> Boolean,
    private val onBeat: (positionUs: Long, pulse: BeatPulse, valid: () -> Boolean) -> Unit,
) : ForwardingAudioSink(downstream) {
    private var analyzer: PcmBeatAnalyzer? = null
    private var format: Format? = null
    private var offsetUs = 0L
    private var bufferPending = false
    @Volatile private var streamGeneration = 0

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        format = inputFormat.takeIf {
            it.sampleMimeType == MimeTypes.AUDIO_RAW && it.pcmEncoding == C.ENCODING_PCM_16BIT &&
                it.channelCount > 0 && it.sampleRate > 0
        }
        resetAnalysis()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!enabled()) {
            if (analyzer != null) resetAnalysis()
        } else if (!bufferPending && presentationTimeUs >= offsetUs) {
            format?.let { analyze(buffer, presentationTimeUs - offsetUs, it) }
        }
        val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        bufferPending = !consumed
        return consumed
    }

    private fun analyze(buffer: ByteBuffer, startUs: Long, format: Format) {
        val detector = analyzer ?: PcmBeatAnalyzer(format.sampleRate, format.channelCount).also { analyzer = it }
        val generation = streamGeneration
        detector.analyze(buffer, startUs) { positionUs, pulse ->
            onBeat(positionUs, pulse) { streamGeneration == generation }
        }
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        if (offsetUs != outputStreamOffsetUs) resetAnalysis()
        offsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun flush() {
        resetAnalysis()
        bufferPending = false
        super.flush()
    }

    override fun reset() {
        resetAnalysis()
        bufferPending = false
        format = null
        offsetUs = 0
        super.reset()
    }

    private fun resetAnalysis() {
        analyzer = null
        streamGeneration++
    }
}
