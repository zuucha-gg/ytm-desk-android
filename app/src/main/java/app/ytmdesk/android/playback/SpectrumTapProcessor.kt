package app.ytmdesk.android.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Lightweight zero-permission PCM spectrum tap for Theater Mode visualizer bars.
 * Passes audio straight through unmodified; performs FFT only when actively observed.
 */
@UnstableApi
internal class SpectrumTapProcessor(
    private val isObserved: () -> Boolean,
    private val onBands: (FloatArray) -> Unit,
) : BaseAudioProcessor() {
    companion object {
        const val BAND_COUNT = 24
        private const val FFT_SIZE = 512
        private const val EMIT_INTERVAL_MS = 28L
    }

    private val ring = FloatArray(FFT_SIZE)
    private var writePos = 0
    private var filled = 0
    private var lastEmitMs = 0L

    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val smoothed = FloatArray(BAND_COUNT)
    private val hann = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        ring.fill(0f)
        smoothed.fill(0f)
        writePos = 0
        filled = 0
    }

    override fun onReset() = onFlush()

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val remaining = inputBuffer.remaining()
        if (isObserved()) {
            val tap = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            val frameBytes = channels * 2
            while (tap.remaining() >= frameBytes) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += tap.short.toFloat() / 32768f
                }
                ring[writePos] = sum / channels
                writePos = (writePos + 1) and (FFT_SIZE - 1)
                if (filled < FFT_SIZE) filled++
            }
            val now = SystemClock.elapsedRealtime()
            if (filled >= FFT_SIZE && now - lastEmitMs >= EMIT_INTERVAL_MS) {
                lastEmitMs = now
                computeAndEmit(inputAudioFormat.sampleRate.coerceAtLeast(8000))
            }
        }
        val output = replaceOutputBuffer(remaining).order(ByteOrder.LITTLE_ENDIAN)
        output.put(inputBuffer).flip()
    }

    private fun computeAndEmit(sampleRate: Int) {
        for (i in 0 until FFT_SIZE) {
            val idx = (writePos + i) and (FFT_SIZE - 1)
            real[i] = ring[idx] * hann[i]
            imag[i] = 0f
        }
        fft(real, imag)

        val nyquist = sampleRate / 2.0
        val minHz = 45.0
        val maxHz = minOf(14_000.0, nyquist * 0.95)
        val out = FloatArray(BAND_COUNT)
        val half = FFT_SIZE / 2

        for (b in 0 until BAND_COUNT) {
            val f0 = minHz * (maxHz / minHz).pow(b.toDouble() / BAND_COUNT)
            val f1 = minHz * (maxHz / minHz).pow((b + 1).toDouble() / BAND_COUNT)
            val bin0 = ((f0 / nyquist) * half).toInt().coerceIn(1, half - 1)
            val bin1 = ((f1 / nyquist) * half).toInt().coerceIn(bin0, half - 1)
            var peak = 0f
            for (k in bin0..bin1) {
                val mag = hypot(real[k], imag[k]) / (FFT_SIZE * 0.25f)
                if (mag > peak) peak = mag
            }
            // Gentle perceptual tilt so highs & mids animate alongside bass.
            val tilt = 0.78f + 0.55f * (b.toFloat() / BAND_COUNT)
            val db = (20f * log10(peak * tilt + 1e-5f) + 46f) / 42f
            val target = db.coerceIn(0f, 1f).pow(1.15f)
            val prev = smoothed[b]
            val next = if (target > prev) prev + (target - prev) * 0.58f else prev + (target - prev) * 0.22f
            smoothed[b] = next
            out[b] = next
        }
        onBands(out)
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = (-2.0 * PI / len)
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
