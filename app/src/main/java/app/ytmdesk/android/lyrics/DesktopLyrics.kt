package app.ytmdesk.android.lyrics

import kotlinx.serialization.json.*
import kotlin.math.roundToLong

/** The desktop cache stores seconds, whereas the Android player clock uses milliseconds. */
internal object DesktopLyrics {
    fun decode(record: JsonObject, expectedVideoId: String?): Lyrics? {
        if (record["schema"]?.jsonPrimitive?.intOrNull != 1) return null
        val track = record["track"] as? JsonObject ?: return null
        val videoId = track["id"]?.jsonPrimitive?.contentOrNull ?: return null
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}")) || (expectedVideoId != null && videoId != expectedVideoId)) return null
        return listOfNotNull(record["enriched"] as? JsonObject, record["original"] as? JsonObject)
            .firstNotNullOfOrNull(::decodeVersion)
    }

    private fun decodeVersion(version: JsonObject): Lyrics? {
        val rows = version["lines"] as? JsonArray ?: return null
        if (rows.size > 1500) return null
        val instrumental = version["instrumental"]?.jsonPrimitive?.booleanOrNull == true
        val source = version["source"]?.jsonPrimitive?.contentOrNull?.ifBlank { null } ?: "PC 歌词缓存"
        val timed = rows.any { (it as? JsonObject)?.timestamp("start") != null }
        val lines = rows.mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val text = row["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val start = row.timestamp("start") ?: if (timed) return@mapNotNull null else 0L
            LyricLine(start, text, row.words("words"), row.timestamp("end"),
                row["translation"]?.jsonPrimitive?.contentOrNull,
                row["romanization"]?.jsonPrimitive?.contentOrNull,
                row.words("translationWords"), row.words("romanizationWords"))
        }
        if (lines.isEmpty() && !instrumental) return null
        val cleaned = if (timed && !instrumental) {
            LrcParser.cleanLines(lines.sortedBy { it.start }, synced = true)
        } else {
            LrcParser.sanitizeJapaneseLines(lines)
        }
        return Lyrics(source, cleaned, timed, instrumental)
    }

    private fun JsonObject.timestamp(key: String): Long? = (get(key) as? JsonPrimitive)?.doubleOrNull
        ?.takeIf { it.isFinite() && it in -60.0..86400.0 }?.let { (it * 1000).roundToLong() }

    private fun JsonObject.words(key: String): List<TimedWord> =
        (get(key) as? JsonArray).orEmpty().take(8000).mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val text = row["text"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val start = row.timestamp("start") ?: return@mapNotNull null
            TimedWord(start, text, row.timestamp("end")?.takeIf { it > start })
        }.sortedBy { it.start }
}
