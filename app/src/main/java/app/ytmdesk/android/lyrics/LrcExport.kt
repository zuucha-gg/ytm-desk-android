package app.ytmdesk.android.lyrics

import java.util.Locale

internal fun formatLrc(title: String, artist: String, lyrics: Lyrics): String = buildString {
    fun stamp(ms: Long, start: Char, end: Char): String {
        val time = ms.coerceAtLeast(0)
        return "%c%02d:%02d.%03d%c".format(Locale.ROOT, start, time / 60000, (time / 1000) % 60, time % 1000, end)
    }
    fun singleLine(text: String) = text.replace('\n', ' ').replace('\r', ' ')
    appendLine("[ti:${singleLine(title)}]")
    if (artist.isNotBlank()) appendLine("[ar:${singleLine(artist)}]")
    for (row in lyrics.lines) {
        val timing = if (lyrics.synced) stamp(row.start, '[', ']') else ""
        val canExportWords = lyrics.synced && row.words.isNotEmpty() &&
            row.words.joinToString("") { it.text }.trim() == row.text.trim()
        val line = if (canExportWords) row.words.joinToString("") { stamp(it.start, '<', '>') + singleLine(it.text) }
            else singleLine(row.text)
        appendLine(timing + line)
        row.romanization?.takeIf { it.isNotBlank() }?.let { appendLine(timing + singleLine(it)) }
        row.translation?.takeIf { it.isNotBlank() }?.let { appendLine(timing + singleLine(it)) }
    }
}
