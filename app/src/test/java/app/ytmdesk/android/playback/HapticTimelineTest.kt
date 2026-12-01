package app.ytmdesk.android.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class HapticTimelineTest {
    private val kick = BeatPulse(84, 42, PulseKind.Kick, 130, 48)
    private val tick = BeatPulse(28, 90, PulseKind.Tick)
    private val groove = BeatPulse(0, 25, PulseKind.Groove, 110, 31)

    @Test fun correctsOnlyWeakAccentsNearAStableSubdivision() {
        val input = listOf(100L, 600L, 1100L, 1600L).map { TimedPulse(it, kick) } +
            TimedPulse(872, tick) + TimedPulse(980, tick)
        val result = refineHapticTimeline(input.sortedBy { it.timeMs })
        assertEquals(listOf(100L, 600L, 850L, 980L, 1100L, 1600L), result.map { it.timeMs })
    }

    @Test fun clearsRoomForTheNextAttackAndDropsUnnecessaryGroove() {
        val input = listOf(TimedPulse(100, kick), TimedPulse(180, tick), TimedPulse(450, groove), TimedPulse(510, kick))
        val result = refineHapticTimeline(input)
        assertEquals(listOf(100L, 180L, 510L), result.map { it.timeMs })
        assertEquals(72, result.first().pulse.bodyMs)
    }
}
