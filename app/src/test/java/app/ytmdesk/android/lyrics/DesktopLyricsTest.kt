package app.ytmdesk.android.lyrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class DesktopLyricsTest {
    @Test fun comparesCacheRevisionsAcrossManifestAndRecordRequests() {
        val manifest = "2026-11-19T00:00:00.100Z"
        assertTrue(cacheRevisionAtLeast(manifest, manifest))
        assertTrue(cacheRevisionAtLeast("2026-11-19T00:00:00.200Z", manifest))
        assertFalse(cacheRevisionAtLeast("2026-11-19T00:00:00.099Z", manifest))
        assertFalse(cacheRevisionAtLeast(null, manifest))
        assertFalse(cacheRevisionAtLeast("bad timestamp", manifest))
    }

    @Test fun preservesEnrichmentAndConvertsEachTimeline() {
        val raw = """{"schema":1,"track":{"id":"abcdefghijk"},"original":{"lines":[{"text":"original"}]},
            "enriched":{"source":"Unison","lines":[{"text":"星","start":1.235,"end":2.345,
            "words":[{"text":"星","start":1.235,"end":2.345}],"translation":"星星","romanization":"hoshi",
            "romanizationWords":[{"text":"hoshi","start":1.3,"end":2.3}],"translationWords":[{"text":"星星","start":1.4,"end":2.1}]}]}}"""
        val record = Json.parseToJsonElement(raw).jsonObject
        val result = DesktopLyrics.decode(record, "abcdefghijk")!!
        assertTrue(result.synced)
        assertEquals("Unison", result.source)
        val line = result.lines.single()
        assertEquals(1235L, line.start)
        assertEquals(2345L, line.words.single().end)
        assertEquals("星星", line.translation)
        assertEquals(1400L, line.translationWords.single().start)
        assertEquals("hoshi", line.romanization)
        assertEquals(2300L, line.romanizationWords.single().end)
        assertNull(DesktopLyrics.decode(record, "ABCDEFGHIJK"))
        assertEquals(result, LyricsSources.candidate("pc-cache:fixture", raw, "")?.lyrics)
    }

    @Test fun retainsInstrumentalAndUntimedRecords() {
        val instrumental = Json.parseToJsonElement("""{"schema":1,"track":{"id":"abcdefghijk"},"original":{"instrumental":true,"lines":[]}}""").jsonObject
        assertTrue(DesktopLyrics.decode(instrumental, "abcdefghijk")!!.instrumental)
        val text = Json.parseToJsonElement("""{"schema":1,"track":{"id":"abcdefghijk"},"original":{"lines":[{"text":"a"},{"text":"b"}]}}""").jsonObject
        assertEquals(listOf("a", "b"), DesktopLyrics.decode(text, "abcdefghijk")!!.lines.map { it.text })
        assertFalse(DesktopLyrics.decode(text, "abcdefghijk")!!.synced)
    }
}
