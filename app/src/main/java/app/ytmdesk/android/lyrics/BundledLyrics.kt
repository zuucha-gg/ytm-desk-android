package app.ytmdesk.android.lyrics

import android.content.res.AssetManager
import kotlinx.serialization.json.*
import java.io.FileNotFoundException

internal class BundledLyrics(private val assets: AssetManager) {
    private val entries by lazy {
        try {
            val raw = assets.open("bundled-lyrics/index.json").bufferedReader().use { it.readText() }
            decodeBundledLyricsIndex(raw)
        } catch (_: FileNotFoundException) {
            emptyList()
        }
    }
    private val byTrack by lazy { entries.groupBy { it.id } }

    fun library(): List<LyricLibraryEntry> = entries
    fun forTrack(id: String): List<LyricLibraryEntry> = byTrack[id].orEmpty()

    fun read(entry: LyricLibraryEntry): String {
        require(entry.bundled && videoId.matches(entry.id) && recordName.matches(entry.fileName))
        return assets.open("bundled-lyrics/v-${entry.id}/${entry.fileName}").bufferedReader().use { it.readText() }
    }
}

private val videoId = Regex("[A-Za-z0-9_-]{11}")
private val recordName = Regex("[a-f0-9]{64}\\.json")

internal fun decodeBundledLyricsIndex(raw: String): List<LyricLibraryEntry> =
    Json.parseToJsonElement(raw).jsonArray.mapNotNull { value ->
        val row = value as? JsonObject ?: return@mapNotNull null
        val id = row["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf(videoId::matches) ?: return@mapNotNull null
        val name = row["file"]?.jsonPrimitive?.contentOrNull?.takeIf(recordName::matches) ?: return@mapNotNull null
        val bytes = row["bytes"]?.jsonPrimitive?.longOrNull?.takeIf { it in 1..6_000_000 } ?: return@mapNotNull null
        LyricLibraryEntry(id, name, row["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { id },
            row["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(), row["source"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            desktop = true, pinned = false, bytes = bytes, bundled = true)
    }.distinctBy { it.id to it.fileName }
