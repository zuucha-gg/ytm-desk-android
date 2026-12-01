package app.ytmdesk.android.playback

import app.ytmdesk.android.catalog.Track
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class ScheduledPlaybackTest {
    private val now = ZonedDateTime.parse("2026-11-20T14:30:45+08:00[Asia/Kuala_Lumpur]")

    @Test fun laterTimeSchedulesToday() {
        val next = nextPlaybackTime(now, LocalTime.of(15, 10))
        assertEquals(now.toLocalDate(), next.toLocalDate())
        assertEquals(LocalTime.of(15, 10), next.toLocalTime())
    }

    @Test fun currentMinuteOrEarlierSchedulesTomorrow() {
        for (time in listOf(LocalTime.of(14, 30), LocalTime.of(6, 0))) {
            val next = nextPlaybackTime(now, time)
            assertEquals(now.toLocalDate().plusDays(1), next.toLocalDate())
            assertEquals(time, next.toLocalTime())
            assertEquals(now.zone, next.zone)
        }
    }

    @Test fun radioKeepsRecommendationOrderAndDoesNotRepeatQueuedTracks() {
        val already = Track("aaaaaaaaaaa", "A", "Artist")
        val next = Track("bbbbbbbbbbb", "B", "Artist")
        val later = Track("ccccccccccc", "C", "Another artist")
        assertEquals(listOf(next, later),
            newRadioTracks(listOf(already, next, next, later), setOf(already.id)))
    }
}
