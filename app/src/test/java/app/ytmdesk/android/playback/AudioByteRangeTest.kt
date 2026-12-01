package app.ytmdesk.android.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioByteRangeTest {
    @Test fun acceptsInclusiveRangeAndSize() {
        assertEquals(AudioByteRange(1024, 512, 4096), AudioByteRange.parse("bytes 1024-1535/4096"))
    }

    @Test fun handlesUnknownLengthAndRejectsInconsistentRanges() {
        assertEquals(AudioByteRange(0, 1, null), AudioByteRange.parse("bytes 0-0/*"))
        assertNull(AudioByteRange.parse("bytes 10-5/80"))
        assertNull(AudioByteRange.parse("bytes 1-5/5"))
        assertNull(AudioByteRange.parse("bytes 0-9223372036854775807/*"))
    }

    @Test fun calculatesRemainingBytesForSeeksAndTrailingChunks() {
        assertEquals(1L, availableBytes(512, 4096, 4095))
        assertEquals(0L, availableBytes(-1, 4096, 4096))
        assertEquals(3072L, availableBytes(-1, 4096, 1024))
        assertEquals(-1L, availableBytes(-1, null, 1024))
    }
}
