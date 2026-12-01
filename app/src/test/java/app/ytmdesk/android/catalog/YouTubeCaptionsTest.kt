package app.ytmdesk.android.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class YouTubeCaptionsTest {
    @Test fun usesOnlyManualTracksFromTheRequestedVideoAndYouTubeHost() {
        val page = Json.parseToJsonElement("""{"videoDetails":{"videoId":"abcdefghijk"},"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[
            {"languageCode":"en","kind":"asr","baseUrl":"https://www.youtube.com/api/timedtext"},
            {"languageCode":"ko","baseUrl":"https://youtube.com.example.org/api/timedtext"},
            {"languageCode":"ja","baseUrl":"https://www.youtube.com/api/timedtext?v=abcdefghijk"}
        ]}}}""").jsonObject
        val item = YouTubeCaptions.manualTracks(page, "abcdefghijk").single()
        assertEquals("ja", item.language)
        assertTrue(item.url.contains("fmt=json3"))
        assertTrue(YouTubeCaptions.manualTracks(page, "01234567890").isEmpty())
    }

    @Test fun convertsCaptionEventsToLineTiming() {
        assertEquals("[01:02.125]test line", YouTubeCaptions.parse("""{"events":[
            {"tStartMs":62125,"segs":[{"utf8":"♪test"},{"utf8":"\nline♪"}]},{"tStartMs":65000}
        ]}"""))
    }
}
