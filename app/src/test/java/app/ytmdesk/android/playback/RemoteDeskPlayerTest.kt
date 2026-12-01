package app.ytmdesk.android.playback

import app.ytmdesk.android.catalog.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteDeskPlayerTest {
    @Test
    fun `paused remote snapshot holds exact position`() {
        val snap = RemotePlaybackSnapshot(
            hostName = "Desktop",
            track = Track("dQw4w9WgXcQ", "Song", "Artist"),
            playing = false,
            positionMs = 42_500L,
            durationMs = 180_000L,
            sampledAtMs = 1_000L,
        )
        assertEquals(42_500L, snap.currentPositionMs())
    }
}
