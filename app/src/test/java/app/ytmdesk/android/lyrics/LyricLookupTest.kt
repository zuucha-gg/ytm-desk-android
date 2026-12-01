package app.ytmdesk.android.lyrics

import app.ytmdesk.android.catalog.Track
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class LyricLookupTest {
    private val track = Track("abcdefghijk", "雑踏、僕らの街 - Wrong World", "Song • TOGENASHI TOGEARI • 200 views")

    @Test fun lookupAcceptsJapaneseTitleAndCleanedArtist() {
        assertEquals("TOGENASHI TOGEARI", cleanLyricArtist(track.artist))
        assertTrue(rankLrclib(record("TOGENASHI TOGEARI", 189), track, 190) != null)
        assertTrue(lyricTitles("Song (Official Video)").contains("Song"))
    }

    @Test fun lookupRejectsAnotherArtistAndDifferentLength() {
        assertNull(rankLrclib(record("Different artist", 190), track, 190))
        assertNull(rankLrclib(record("TOGENASHI TOGEARI", 255), track, 190))
    }

    private fun record(artist: String, duration: Int) = buildJsonObject {
        put("trackName", "雑踏、僕らの街")
        put("artistName", artist)
        put("duration", duration)
        put("syncedLyrics", "[00:01.00]lyrics")
    }
}
