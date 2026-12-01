package app.ytmdesk.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricClockTest {
    @Test fun advancesAtPlaybackSpeedBetweenUpdates() {
        val clock = LyricClock(10_000, 1000, 20_000, 1.5, true, false)
        assertEquals(10_375L, clock.at(1250))
    }

    @Test fun stopsWhenPausedWhenSamplesGoStaleAndAtSongEnd() {
        val clock = LyricClock(10_000, 1000, 20_000, 1.0, true, true)
        assertEquals(10_000L, clock.copy(playing = false).at(4000))
        assertEquals(15_500L, clock.at(8000))
        assertEquals(10_700L, clock.copy(remote = false).at(8000))
        assertEquals(10_500L, clock.copy(duration = 10_500).at(8000))
    }
}
