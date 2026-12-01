package app.ytmdesk.android.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class CarMediaPageTest {
    @Test fun pagesSongsAndRejectsInvalidOrOversizedOffsets() {
        val songs = (0..24).toList()
        assertEquals((10..19).toList(), mediaPage(songs, 1, 10))
        assertEquals((20..24).toList(), mediaPage(songs, 2, 10))
        assertEquals(emptyList<Int>(), mediaPage(songs, -1, 10))
        assertEquals(emptyList<Int>(), mediaPage(songs, Int.MAX_VALUE, Int.MAX_VALUE))
    }
}
