package app.ytmdesk.android.playback

import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.lyrics.*
import org.junit.Assert.*
import org.junit.Test

class QueueAndExportTest {
    @Test fun restoresTrackIndexAndPositionAndRejectsUnknownEntry() {
        val queue = SavedQueue(listOf(Track("abcdefghijk", "A", "B")), 0, 4812, true, 1)
        assertEquals(queue, SavedQueue.decode(queue.encode()))
        assertNull(SavedQueue.decode(queue.copy(index = 1).encode()))
    }

    @Test fun exportsSourceWordTimingAndAuxiliaryLyrics() {
        val lyrics = Lyrics("fixture", listOf(LyricLine(1500, "詞", listOf(TimedWord(1550, "詞")),
            translation = "word", romanization = "kotoba")), true)
        val lrc = formatLrc("Test", "Artist", lyrics)
        assertTrue(lrc.contains("[00:01.500]<00:01.550>詞\n[00:01.500]kotoba\n[00:01.500]word"))
    }
}
