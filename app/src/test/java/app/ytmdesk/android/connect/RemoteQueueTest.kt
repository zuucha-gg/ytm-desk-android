package app.ytmdesk.android.connect

import org.junit.Assert.*
import org.junit.Test

class RemoteQueueTest {
    @Test fun repeatedSongIdsKeepTheirDistinctQueuePositions() {
        val queue = RemoteQueue.parse("""{"items":[{"id":"abcdefghijk","index":3,"title":"Song","selected":false},{"id":"abcdefghijk","index":7,"title":"Song","selected":true}]}""")
        assertEquals(listOf(3, 7), queue.entries.map { it.index })
        assertFalse(queue.entries.first().selected)
        assertTrue(queue.entries.last().selected)
    }
    @Test fun singleRepeatAndShuffleCanCoexist() {
        val queue = RemoteQueue.parse("""{"items":[],"options":{"shuffle":{"pressed":true},"repeat":{"pressed":true,"mode":"one"}}}""")
        assertEquals(true, queue.shuffle)
        assertEquals(1, queue.repeat)
    }
    @Test fun invalidEntriesNeverBecomeCommands() {
        assertTrue(RemoteQueue.parse("""{"items":[{"id":"../invalid","index":0},{"id":"abcdefghijk","index":-1}]}""").entries.isEmpty())
    }
}
