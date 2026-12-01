package app.ytmdesk.android.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamChunkDataSourceTest {
    @Test
    fun stripsRangeQueryParameterWhilePreservingSignatureParams() {
        val raw = "https://r1.googlevideo.com/videoplayback?itag=251&range=0-123456&cpn=abc&n=xyz"
        assertEquals(
            "https://r1.googlevideo.com/videoplayback?itag=251&cpn=abc&n=xyz",
            withoutRangeParam(raw),
        )
        assertEquals(
            "https://r1.googlevideo.com/videoplayback",
            withoutRangeParam("https://r1.googlevideo.com/videoplayback?range=0-999"),
        )
        assertEquals(7654321L, totalFromContentRange("bytes 0-4194303/7654321"))
        assertNull(totalFromContentRange("bytes 0-10/*"))
    }
}
