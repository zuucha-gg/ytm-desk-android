package app.ytmdesk.android.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledLyricsTest {
    @Test fun indexOnlyExposesValidUniqueReadOnlyRecords() {
        val file = "${"a".repeat(64)}.json"
        val record = """{"videoId":"abcdefghijk","file":"$file","title":"Song","bytes":42}"""
        val invalid = """{"videoId":"abcdefghijk","file":"../$file","bytes":42}"""
        val rows = decodeBundledLyricsIndex("[$record,$invalid,$record]")
        assertEquals(1, rows.size)
        assertEquals(file, rows.single().fileName)
        assertTrue(rows.single().bundled)
        assertTrue(rows.single().desktop)
    }
}
