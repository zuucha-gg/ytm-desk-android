package app.ytmdesk.android.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal data class PeakFilter(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
    fun responseDb(hz: Double, sampleRate: Int): Double {
        val omega = 2 * PI * hz / sampleRate
        val c1 = cos(omega)
        val s1 = sin(omega)
        val c2 = cos(2 * omega)
        val s2 = sin(2 * omega)
        val top = (b0 + b1 * c1 + b2 * c2).pow(2) + (b1 * s1 + b2 * s2).pow(2)
        val bottom = (1 + a1 * c1 + a2 * c2).pow(2) + (a1 * s1 + a2 * s2).pow(2)
        return 10 * log10(top / bottom)
    }
}

internal fun eqFilters(curve: EqualizerCurve, sampleRate: Int): List<PeakFilter> =
    EQ_FREQUENCIES.zip(curve.bands).mapNotNull { (hz, gain) ->
        if (gain == 0 || hz >= sampleRate / 2) return@mapNotNull null
        // Same peaking filter and Q as the Windows player's equalizer.
        val omega = 2 * PI * hz / sampleRate
        val a = 10.0.pow(gain / 4000.0)
        val alpha = sin(omega) / (2 * 1.15)
        val a0 = 1 + alpha / a
        val b1 = -2 * cos(omega) / a0
        PeakFilter((1 + alpha * a) / a0, b1, (1 - alpha * a) / a0, b1, (1 - alpha / a) / a0)
    }

internal fun eqResponse(filters: List<PeakFilter>, sampleRate: Int): List<Double> = List(128) { i ->
    val hi = minOf(20_000.0, sampleRate * .49)
    val hz = 20.0 * (hi / 20.0).pow(i / 127.0)
    filters.sumOf { it.responseDb(hz, sampleRate) }
}

internal fun eqInputDb(curve: EqualizerCurve, peakDb: Double): Double {
    val preamp = curve.preamp / 100.0
    return if (curve.autoHeadroom) preamp - maxOf(0.0, preamp + peakDb) else preamp
}

private class FilterBank(state: EqualizerState, sampleRate: Int, val channels: Int) {
    private val curve = state.curve
    private val filters = if (state.enabled) eqFilters(curve, sampleRate) else emptyList()
    private val gain = if (state.enabled) 10.0.pow(eqInputDb(curve, eqResponse(filters, sampleRate).maxOrNull() ?: 0.0) / 20) else 1.0
    private val stereoBalance = if (state.enabled && channels == 2) curve.balance / 100.0 else 0.0
    private val first = DoubleArray(filters.size * channels)
    private val second = DoubleArray(filters.size * channels)
    val bypass = filters.isEmpty() && gain == 1.0 && stereoBalance == 0.0

    fun process(input: Int, channel: Int): Double {
        var signal = input * gain
        for (index in filters.indices) {
            val filter = filters[index]
            val slot = index * channels + channel
            val output = filter.b0 * signal + first[slot]
            first[slot] = filter.b1 * signal - filter.a1 * output + second[slot]
            second[slot] = filter.b2 * signal - filter.a2 * output
            signal = output
        }
        return when (channel) {
            0 -> signal * (1 - maxOf(0.0, stereoBalance))
            1 -> signal * (1 + minOf(0.0, stereoBalance))
            else -> signal
        }
    }
}

@UnstableApi
internal class EqualizerProcessor(private val settings: () -> EqualizerState) : BaseAudioProcessor() {
    private var current: FilterBank? = null
    private var previous: FilterBank? = null
    private var applied: EqualizerState? = null
    private var transition = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        current = null
        previous = null
        applied = null
        transition = 0
    }

    override fun onReset() = onFlush()

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Media3 can pass its shared EMPTY_BUFFER while draining the pipeline.
        if (!inputBuffer.hasRemaining()) return
        val settings = settings()
        val sampleRate = inputAudioFormat.sampleRate
        val channels = inputAudioFormat.channelCount
        if (transition == 0 && (applied?.enabled != settings.enabled || applied?.curve != settings.curve)) {
            previous = current
            current = FilterBank(settings, sampleRate, channels)
            applied = settings
            transition = if (previous != null) 512 else 0
        }
        val bank = current ?: return
        val output = replaceOutputBuffer(inputBuffer.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        if (bank.bypass && transition == 0) {
            output.put(inputBuffer).flip()
            return
        }
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        while (inputBuffer.remaining() >= channels * 2) {
            val old = previous
            val mix = 1.0 - transition / 512.0
            for (channel in 0 until channels) {
                val input = inputBuffer.short.toInt()
                val value = bank.process(input, channel)
                val blended = if (old != null) old.process(input, channel) * (1 - mix) + value * mix else value
                output.putShort(blended.roundToInt().coerceIn(-32768, 32767).toShort())
            }
            if (transition > 0 && --transition == 0) previous = null
        }
        // Media3 supplies whole PCM frames; leave unexpected trailing bytes untouched.
        if (inputBuffer.hasRemaining()) output.put(inputBuffer)
        output.flip()
    }
}
