package app.ytmdesk.android.lyrics

import app.ytmdesk.android.catalog.Track
import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.json.*

internal fun cleanLyricArtist(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .split('•', '·').map(String::trim)
    .dropWhile { it.matches(Regex("(?i)song|video|歌曲|视频|影片|曲|노래")) }
    .firstOrNull().orEmpty().replace(Regex("(?i)\\s*-\\s*Topic$|VEVO$"), "").trim()

internal fun lyricTitles(value: String): List<String> {
    val title = Normalizer.normalize(value, Normalizer.Form.NFKC).trim()
    val stripNoise: (String) -> String = { s ->
        s.replace(Regex("(?i)\\s*[\\[(【]([^\\])】]*(?:official|music video|lyric|audio|\\bcover\\b|カバー|歌詞)[^\\])】]*)[\\])】]"), "").trim()
    }
    if (title.startsWith("(")) {
        val sep = title.indexOf(") - ")
        if (sep > 1 && sep + 4 < title.length) {
            val orig = title.substring(1, sep).trim()
            val loc = title.substring(sep + 4).trim()
            return listOf(orig, stripNoise(orig), loc, stripNoise(loc), title)
                .filter(String::isNotBlank)
                .distinct()
        }
    }
    val cleaned = stripNoise(title)
    return listOf(title, cleaned, cleaned.substringBefore(" - ").trim()).filter(String::isNotBlank).distinct()
}

internal fun foldLyricText(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")

internal fun rankLrclib(row: JsonObject, track: Track, duration: Int): Int? {
    val title = row["trackName"]?.jsonPrimitive?.contentOrNull ?: return null
    val artist = row["artistName"]?.jsonPrimitive?.contentOrNull ?: return null
    val titleForms = lyricTitles(track.title).map(::foldLyricText)
    val artistKey = foldLyricText(cleanLyricArtist(track.artist))
    val candidate = foldLyricText(cleanLyricArtist(artist))
    if (artistKey.isBlank() || candidate.isBlank() || candidate != artistKey) return null
    val titleMatch = lyricTitles(title).map(::foldLyricText).intersect(titleForms.toSet()).any { it.isNotBlank() }
    if (!titleMatch) return null
    val candidateDuration = row["duration"]?.jsonPrimitive?.doubleOrNull
    val delta = if (duration > 0 && candidateDuration != null) kotlin.math.abs(duration - candidateDuration) else 0.0
    if (delta > 12) return null
    return (if (foldLyricText(title) == titleForms.firstOrNull()) 40 else 25) +
        (if (!row["syncedLyrics"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()) 20 else 0) - delta.toInt()
}
