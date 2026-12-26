package app.ytmdesk.android.lyrics

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater

class NewLyricSourcesTest {
    private fun encodeSyntheticKrc(plainKrc: String): ByteArray {
        val rawBytes = plainKrc.toByteArray(Charsets.UTF_8)
        val deflater = Deflater()
        val compressed = try {
            deflater.setInput(rawBytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
        val key = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
        val result = ByteArray(4 + compressed.size)
        result[0] = 'k'.code.toByte()
        result[1] = 'r'.code.toByte()
        result[2] = 'c'.code.toByte()
        result[3] = '1'.code.toByte()
        for (i in compressed.indices) {
            result[4 + i] = ((compressed[i].toInt() and 0xFF) xor key[i % key.size]).toByte()
        }
        return result
    }

    @Test
    fun decodesKrcXorZlibAndParsesWordTimingAndEmbeddedTranslation() {
        val langJson = """{"content":[{"type":1,"lyricContent":[["你好世界"],["晚安月亮"]]}]}"""
        val langB64 = Base64.getEncoder().encodeToString(langJson.toByteArray(Charsets.UTF_8))
        val plainKrc = """
            [ti:Test Song]
            [language:$langB64]
            [1000,2000]<0,800,0>Hello <800,1200,0>World
            [4000,1500]<0,700,0>Good <700,800,0>Night
        """.trimIndent()

        val encoded = encodeSyntheticKrc(plainKrc)
        val decoded = RichLyricsParser.decodeKrcBytes(encoded)
        assertNotNull(decoded)

        val lyrics = RichLyricsParser.parse(decoded!!, "酷狗 KRC")
        assertTrue(lyrics.synced)
        assertEquals("酷狗 KRC", lyrics.source)
        assertEquals(2, lyrics.lines.size)

        val first = lyrics.lines[0]
        assertEquals(1000L, first.start)
        assertEquals(3000L, first.end)
        assertEquals("Hello World", first.text)
        assertEquals("你好世界", first.translation)
        assertEquals(2, first.words.size)
        assertEquals(1000L, first.words[0].start)
        assertEquals(1800L, first.words[0].end)
        assertEquals("Hello ", first.words[0].text)
        assertEquals(1800L, first.words[1].start)
        assertEquals(3000L, first.words[1].end)
        assertEquals("World", first.words[1].text)

        val second = lyrics.lines[1]
        assertEquals("Good Night", second.text)
        assertEquals("晚安月亮", second.translation)

        // Rejects invalid header
        assertNull(RichLyricsParser.decodeKrcBytes("bad!".toByteArray()))
    }

    @Test
    fun matchesAmllJsonlIndexAndParsesTtmlXTranslationAndXRoman() {
        val jsonl = """
            {"rawLyricFile":"123456-yoasobi-yoru.ttml","metadata":[["musicName",["夜に駆ける"]],["artists",["YOASOBI"]]]}
            {"rawLyricFile":"999999-other.ttml","metadata":[["musicName",["Another Song"]],["artists",["Other Artist"]]]}
        """.trimIndent()
        val entries = parseAmllIndex(jsonl)
        assertEquals(2, entries.size)

        val matched = matchAmllEntry(entries, "夜に駆ける (Official Audio)", "YOASOBI")
        assertNotNull(matched)
        assertEquals("123456-yoasobi-yoru.ttml", matched!!.rawLyricFile)
        assertNull(matchAmllEntry(entries, "Nonexistent Track", "Unknown"))

        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:01.000" end="00:04.000">
                  <span begin="00:01.000" end="00:02.000">夜に</span><span begin="00:02.000" end="00:04.000">駆ける</span>
                  <span ttm:role="x-translation">奔向夜晚</span>
                  <span ttm:role="x-roman">yoru ni kakeru</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = RichLyricsParser.parse(ttml, "AMLL TTML")
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines.single()
        assertEquals("夜に駆ける", line.text)
        assertEquals("奔向夜晚", line.translation)
        assertEquals("yoru ni kakeru", line.romanization)
        assertEquals(2, line.words.size)
    }

    @Test
    fun parsesBingBatchTranslationJsonResponse() {
        val raw = """
            [
              {"translations":[{"text":"奔向夜晚","to":"zh-Hans"}]},
              {"translations":[{"text":"在星光下","to":"zh-Hans"}]}
            ]
        """.trimIndent()
        val rows = parseBingBatchTranslations(raw, 2)
        assertEquals(listOf("奔向夜晚", "在星光下"), rows)
        assertEquals(listOf<String?>(null, null), parseBingBatchTranslations("not-json", 2))
    }
}
