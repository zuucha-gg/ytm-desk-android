package app.ytmdesk.android.playback

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

internal enum class PulseKind { Kick, Snare, Tick, Groove }

/**
 * One haptic gesture: an optional sharp click ([intensity] > 0) followed by an optional soft
 * decaying body ([bodyMs] > 0). All levels are 0..100.
 */
internal data class BeatPulse(
    val intensity: Int,
    val sharpness: Int,
    val kind: PulseKind = PulseKind.Kick,
    val bodyMs: Int = 0,
    val bodyIntensity: Int = 0,
    val bodySharpness: Int = 20,
) {
    fun scaled(percent: Int): BeatPulse {
        if (percent == 100) return this
        fun level(value: Int) = (value * percent / 100.0).toInt().coerceIn(0, 100)
        return copy(intensity = level(intensity), bodyIntensity = level(bodyIntensity))
    }
}

/**
 * Real-time onset detector working on ~8 kHz mono audio. It tracks three bands (bass, low-mid,
 * treble), normalises them against a slowly decaying per-track peak so that quiet and loud masters
 * feel alike, and emits graded pulses: kicks with a body, softer snare/clap accents, treble ticks
 * and a low "groove" layer while bass is sustained.
 */
internal class BeatOnsets(sampleRate: Int) {
    val step = (sampleRate / 8_000).coerceAtLeast(1)
    private val windowSize = (sampleRate / step / 64).coerceAtLeast(1)
    private val bassFilter = Band(1.0 - exp(-2 * PI * 135 * step / sampleRate))
    private val midFilter = Band(1.0 - exp(-2 * PI * 1500 * step / sampleRate))
    private val bass = Envelope()
    private val mid = Envelope()
    private val high = Envelope()
    private var bassPeak = 0.0
    private var midPeak = 0.0
    private var highPeak = 0.0
    private var samples = 0
    private var windows = 0
    private var lastKickUs: Long? = null
    private var lastPulseUs = -100_000L
    private var busyUntilUs = 0L

    fun sample(value: Double, positionUs: Long): BeatPulse? {
        val low = bassFilter.update(value)
        val lowPass = midFilter.update(value)
        bass.add(low)
        mid.add(lowPass - low)
        high.add(value - lowPass)
        if (++samples < windowSize) return null

        val bassAttack = bass.attack(samples, floor = 0.022, relative = 1.45, rise = 1.2, margin = 0.007)
        val midAttack = mid.attack(samples, floor = 0.05, relative = 2.0, rise = 1.7, margin = 0.014)
        val highAttack = high.attack(samples, floor = 0.03, relative = 2.2, rise = 1.9, margin = 0.01)
        samples = 0
        bassPeak = maxOf(bass.level, bassPeak * PEAK_DECAY)
        midPeak = maxOf(mid.level, midPeak * PEAK_DECAY)
        highPeak = maxOf(high.level, highPeak * PEAK_DECAY)
        if (++windows < 3 || positionUs - lastPulseUs < MIN_GAP_US) return null

        val bassNorm = norm(bass.level, bassPeak, 0.06)
        val midNorm = norm(mid.level, midPeak, 0.08)
        val highNorm = norm(high.level, highPeak, 0.05)
        val sinceKick = lastKickUs?.let { positionUs - it }

        if (bassAttack && bass.level >= mid.level * 0.35 && (sinceKick == null || sinceKick >= 150_000)) {
            lastKickUs = positionUs
            lastPulseUs = positionUs
            val intensity = (42 + 56 * bassNorm.pow(0.8)).toInt()
            // A kick with a lot of beater click is sharper; a pure sub thump is rounder.
            val clickShare = mid.level / (bass.level + mid.level + 1e-6)
            val bodyMs = (60 + 110 * bassNorm).toInt()
            busyUntilUs = positionUs + bodyMs * 1_000L
            return BeatPulse(intensity, (28 + 34 * clickShare).toInt().coerceIn(26, 62), PulseKind.Kick,
                bodyMs, (intensity * 0.5).toInt(), 18)
        }
        val established = sinceKick != null && sinceKick <= 2_000_000
        if (midAttack && established && mid.level > bass.level * 1.4) {
            lastPulseUs = positionUs
            val intensity = (36 + 42 * midNorm).toInt()
            busyUntilUs = positionUs + 36_000
            return BeatPulse(intensity, (62 + 20 * midNorm).toInt(), PulseKind.Snare, 36, (intensity * 0.3).toInt(), 45)
        }
        if (highAttack && established && positionUs >= busyUntilUs && high.level > bass.level * 0.9) {
            lastPulseUs = positionUs
            return BeatPulse((18 + 28 * highNorm).toInt(), 90, PulseKind.Tick)
        }
        // Sustained low-frequency energy between hits: a soft continuous layer instead of silence.
        if (positionUs >= busyUntilUs && bass.level >= 0.05 && bass.level >= bassPeak * 0.35) {
            lastPulseUs = positionUs
            busyUntilUs = positionUs + GROOVE_MS * 1_000L
            return BeatPulse(0, 25, PulseKind.Groove, GROOVE_MS, (12 + 26 * bassNorm).toInt(), 22)
        }
        return null
    }

    private fun norm(level: Double, peak: Double, floor: Double) = (level / maxOf(peak, floor)).coerceIn(0.0, 1.0)

    private class Band(private val coefficient: Double) {
        private var level = 0.0
        fun update(value: Double): Double {
            level += coefficient * (value - level)
            return level
        }
    }

    private class Envelope {
        var level = 0.0
            private set
        private var energy = 0.0
        private var baseline = 0.0

        fun add(sample: Double) {
            energy += sample * sample
        }

        fun attack(samples: Int, floor: Double, relative: Double, rise: Double, margin: Double): Boolean {
            val next = sqrt(energy / samples)
            val rising = next > maxOf(floor, baseline * relative) && next > level * rise + margin
            level = next
            baseline += 0.075 * (next - baseline)
            energy = 0.0
            return rising
        }
    }

    private companion object {
        const val MIN_GAP_US = 70_000L
        const val GROOVE_MS = 110
        /** Per ~15 ms window: roughly a 10 s time constant. */
        const val PEAK_DECAY = 0.9985
    }
}

internal class PcmBeatAnalyzer(private val sampleRate: Int, private val channels: Int) {
    private val detector = BeatOnsets(sampleRate)

    fun analyze(buffer: ByteBuffer, startUs: Long, onBeat: (Long, BeatPulse) -> Unit) {
        val frames = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val stride = channels * Short.SIZE_BYTES
        val first = frames.position()
        var index = first
        while (index <= frames.limit() - stride) {
            val left = frames.getShort(index).toDouble()
            val mono = if (channels > 1) (left + frames.getShort(index + 2)) * 0.5 else left
            val positionUs = startUs + (index - first) / stride * 1_000_000L / sampleRate
            detector.sample(mono / 32768.0, positionUs)?.let { onBeat(positionUs, it) }
            index += detector.step * stride
        }
    }
}
