package app.ytmdesk.android.lyrics

import org.junit.Assert.*
import org.junit.Test

class RichLyricsParserTest {
    @Test fun ttmlSeparatesOriginalTranslationAndRomanization() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="00:01.000" end="3s"><span begin="1s" end="2s">夜空</span><span begin="2s" end="3s">を見る</span><span ttm:role="x-translation">仰望夜空</span><span ttm:role="x-romanization">yozora wo miru</span></p></div></body></tt>"""
        val line = RichLyricsParser.parse(raw, "test").lines.single()
        assertEquals("夜空を見る", line.text)
        assertEquals("仰望夜空", line.translation)
        assertEquals("yozora wo miru", line.romanization)
        assertEquals(2, line.words.size)
        assertEquals(3000L, line.end)
    }
    @Test fun qrcTimesRemainMilliseconds() {
        val line = RichLyricsParser.parse("[1250,2000]Hello(1250,1000) world(2250,1000)", "test").lines.single()
        assertEquals(1250L, line.start)
        assertEquals("Hello world", line.text)
        assertEquals(3250L, line.words.last().end)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsExternalEntities() {
        RichLyricsParser.parse("""<!DOCTYPE tt [<!ENTITY x SYSTEM "file:///private">]><tt><body><p begin="1s">&x;</p></body></tt>""", "test")
    }
    @Test fun ttmlSynthesizesIntroAndMidSongInterludes() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="10s" end="12s">First</p><p begin="20s" end="22s">Second</p></div></body></tt>"""
        val lines = RichLyricsParser.parse(raw, "test").lines
        assertEquals(listOf("♪ ♪ ♪", "First", "♪ ♪ ♪", "Second"), lines.map { it.text })
        assertEquals(listOf(0L, 10_000L, 12_800L, 20_000L), lines.map { it.start })
    }
}
