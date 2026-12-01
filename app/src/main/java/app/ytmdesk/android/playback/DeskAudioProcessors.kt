package app.ytmdesk.android.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import app.ytmdesk.android.DeskOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time stereo DSP processor supporting:
 * 1) Karaoke Vocal Removal (mid subtraction with low-frequency bass retention)
 * 2) Adaptive Loudness Normalization (RMS envelope follower targeting -14 dBFS with soft limiting)
 */
@UnstableApi
internal class DeskDspAudioProcessor(private val options: () -> DeskOptions) : BaseAudioProcessor() {
    private var lowPassCoeff = 0.025
    private var lowMidState = 0.0
    private var rmsEnergy = 0.02
    private var currentGain = 1.0
    // Real-time stereo Schroeder comb delay lines for universal software reverb (room / hall)
    private var sampleRate = 44100
    private var delayBufL = FloatArray(1)
    private var delayBufR = FloatArray(1)
    private var delayPos = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET
        val sr = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        sampleRate = sr
        // 150 Hz low-pass for keeping kick/bass in karaoke mode
        lowPassCoeff = 1.0 - exp(-2.0 * PI * 150.0 / sr)
        val maxDelay = (sr * 0.14).roundToInt().coerceAtLeast(512)
        if (delayBufL.size != maxDelay) {
            delayBufL = FloatArray(maxDelay)
            delayBufR = FloatArray(maxDelay)
            delayPos = 0
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        lowMidState = 0.0
        rmsEnergy = 0.02
        currentGain = 1.0
        delayBufL.fill(0f)
        delayBufR.fill(0f)
        delayPos = 0
    }

    override fun onReset() = onFlush()

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val opts = options()
        val vocal = opts.vocalRemoval && inputAudioFormat.channelCount == 2
        val norm = opts.loudnessNormalization
        val reverb = opts.reverbPreset.takeIf { it == "room" || it == "hall" }
        val output = replaceOutputBuffer(inputBuffer.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        if (!vocal && !norm && reverb == null) {
            output.put(inputBuffer).flip()
            return
        }
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        val channels = inputAudioFormat.channelCount
        val bufLen = delayBufL.size
        val tap1L = ((if (reverb == "hall") 0.047 else 0.024) * sampleRate).roundToInt().coerceIn(1, bufLen - 1)
        val tap2L = ((if (reverb == "hall") 0.097 else 0.049) * sampleRate).roundToInt().coerceIn(1, bufLen - 1)
        val tap1R = ((if (reverb == "hall") 0.053 else 0.029) * sampleRate).roundToInt().coerceIn(1, bufLen - 1)
        val tap2R = ((if (reverb == "hall") 0.113 else 0.058) * sampleRate).roundToInt().coerceIn(1, bufLen - 1)
        val wetMix = if (reverb == "hall") 0.24 else 0.15
        val feedback = if (reverb == "hall") 0.42f else 0.26f
        while (inputBuffer.remaining() >= channels * 2) {
            if (channels == 2) {
                var l = inputBuffer.short / 32768.0
                var r = inputBuffer.short / 32768.0
                if (vocal) {
                    val mid = (l + r) * 0.5
                    val side = (l - r) * 0.5
                    lowMidState += lowPassCoeff * (mid - lowMidState)
                    val keptBass = lowMidState * 0.90
                    l = side * 1.25 + keptBass
                    r = -side * 1.25 + keptBass
                }
                if (reverb != null && bufLen > 64) {
                    val i1L = (delayPos - tap1L + bufLen) % bufLen
                    val i2L = (delayPos - tap2L + bufLen) % bufLen
                    val i1R = (delayPos - tap1R + bufLen) % bufLen
                    val i2R = (delayPos - tap2R + bufLen) % bufLen
                    val wetL = (delayBufL[i1L] * 0.65 + delayBufL[i2L] * 0.35)
                    val wetR = (delayBufR[i1R] * 0.65 + delayBufR[i2R] * 0.35)
                    delayBufL[delayPos] = (l.toFloat() + wetR.toFloat() * feedback).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayPos] = (r.toFloat() + wetL.toFloat() * feedback).coerceIn(-1.5f, 1.5f)
                    delayPos = (delayPos + 1) % bufLen
                    l = softLimit(l * (1.0 - wetMix * 0.35) + wetL * wetMix)
                    r = softLimit(r * (1.0 - wetMix * 0.35) + wetR * wetMix)
                }
                if (norm) {
                    val power = (l * l + r * r) * 0.5
                    val alpha = if (power > rmsEnergy) 0.002 else 0.00025
                    rmsEnergy += alpha * (power - rmsEnergy)
                    val rms = sqrt(rmsEnergy.coerceAtLeast(1e-7))
                    // Target -14 dBFS RMS (~0.20)
                    val desiredGain = (0.20 / rms).coerceIn(0.45, 2.6)
                    currentGain += 0.0015 * (desiredGain - currentGain)
                    l = softLimit(l * currentGain)
                    r = softLimit(r * currentGain)
                }
                output.putShort((l * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort())
                output.putShort((r * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort())
            } else {
                for (c in 0 until channels) {
                    var s = inputBuffer.short / 32768.0
                    if (norm) {
                        val power = s * s
                        val alpha = if (power > rmsEnergy) 0.002 else 0.00025
                        rmsEnergy += alpha * (power - rmsEnergy)
                        val rms = sqrt(rmsEnergy.coerceAtLeast(1e-7))
                        val desiredGain = (0.20 / rms).coerceIn(0.45, 2.6)
                        currentGain += 0.0015 * (desiredGain - currentGain)
                        s = softLimit(s * currentGain)
                    }
                    output.putShort((s * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        if (inputBuffer.hasRemaining()) output.put(inputBuffer)
        output.flip()
    }

    private fun softLimit(sample: Double): Double =
        if (sample > 0.9 || sample < -0.9) tanh(sample) else sample
}
