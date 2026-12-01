package app.ytmdesk.android.playback

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatOnsetsTest {
    private fun List<Pair<Long, BeatPulse>>.of(kind: PulseKind) = filter { it.second.kind == kind }

    @Test fun shortBassBurstsProduceOneKickEachWithABody() {
        val bursts = listOf(320L, 820L, 1320L)
        val kicks = analyze { ms, time ->
            if (bursts.any { ms in it until it + 85 }) 0.6 * sin(2 * PI * 70 * time) else 0.0
        }.of(PulseKind.Kick)
        assertEquals(bursts.size, kicks.size)
        assertTrue(kicks.zip(bursts).all { (hit, start) -> hit.first in start..start + 40 })
        assertTrue(kicks.all { it.second.intensity > 0 && it.second.bodyMs >= 60 && it.second.bodyIntensity > 0 })
    }

    @Test fun softerKicksGetWeakerPulsesThanLoudOnes() {
        val kicks = analyze { ms, time ->
            val level = if (ms in 320L..405L) 0.6 else if (ms in 820L..905L) 0.18 else 0.0
            level * sin(2 * PI * 70 * time)
        }.of(PulseKind.Kick)
        assertEquals(2, kicks.size)
        assertTrue(kicks[1].second.intensity < kicks[0].second.intensity)
    }

    @Test fun midrangeStrikeBetweenKicksMakesASharperSofterAccent() {
        val hits = analyze { ms, time ->
            when (ms) {
                in 320L..397L, in 820L..897L -> 0.5 * sin(2 * PI * 70 * time)
                in 580L..601L -> 0.5 * sin(2 * PI * 950 * time)
                else -> 0.0
            }
        }
        val kicks = hits.of(PulseKind.Kick)
        val snares = hits.of(PulseKind.Snare)
        assertEquals(2, kicks.size)
        assertEquals(1, snares.size)
        assertTrue(snares[0].second.sharpness > kicks[0].second.sharpness)
        assertTrue(snares[0].second.intensity < kicks[0].second.intensity)
    }

    @Test fun sustainedBassBetweenHitsAddsASoftContinuousLayer() {
        val grooves = analyze { _, time -> 0.3 * sin(2 * PI * 60 * time) }.of(PulseKind.Groove)
        assertTrue(grooves.size >= 5)
        assertTrue(grooves.all { it.second.intensity == 0 && it.second.bodyIntensity in 1..40 })
    }

    @Test fun sustainedHighFrequencyDoesNotProducePulses() {
        assertTrue(analyze { _, time -> 0.2 * sin(2 * PI * 1300 * time) }.isEmpty())
    }

    @Test fun silenceProducesNothing() {
        assertTrue(analyze { _, _ -> 0.0 }.isEmpty())
    }

    @Test fun strengthScalesBothClickAndBodyAndStaysInRange() {
        val pulse = BeatPulse(80, 40, PulseKind.Kick, 100, 40)
        assertEquals(BeatPulse(100, 40, PulseKind.Kick, 100, 50), pulse.scaled(125))
        assertEquals(BeatPulse(40, 40, PulseKind.Kick, 100, 20), pulse.scaled(50))
        assertEquals(100, pulse.scaled(160).intensity)
        assertEquals(pulse, pulse.scaled(100))
    }

    private fun analyze(signal: (Long, Double) -> Double): List<Pair<Long, BeatPulse>> {
        val sampleRate = 48_000
        val detector = BeatOnsets(sampleRate)
        return buildList {
            for (frame in 0 until sampleRate * 2 step detector.step) {
                val micros = frame * 1_000_000L / sampleRate
                val millis = micros / 1000
                detector.sample(signal(millis, frame.toDouble() / sampleRate), micros)?.let {
                    add(millis to it)
                }
            }
        }
    }
}
