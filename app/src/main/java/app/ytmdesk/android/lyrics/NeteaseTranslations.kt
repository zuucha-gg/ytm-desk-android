package app.ytmdesk.android.lyrics

import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.core.awaitResponse
import app.ytmdesk.android.core.readLimited
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs
import kotlin.math.ceil

internal fun parseNeteaseSongId(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.matches(Regex("[0-9]{1,20}"))) return trimmed
    val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    val fixed = normalized.replace("/#/song", "/song")
    val url = fixed.toHttpUrlOrNull() ?: return null
    val host = url.host.lowercase()
    if (host != "music.163.com" && host != "y.music.163.com") return null
    val id = url.queryParameter("id")?.trim().orEmpty()
    return id.takeIf { it.matches(Regex("[0-9]{1,20}")) }
}

internal class NeteaseTranslations(private val client: OkHttpClient) {
    suspend fun fetchManual(id: String, lyrics: Lyrics): Map<Int, String> {
        if (!id.matches(Regex("[0-9]{1,20}"))) return emptyMap()
        val url = "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
            .addQueryParameter("id", id).addQueryParameter("lv", "-1").addQueryParameter("tv", "-1").build()
        val record = json(Request.Builder().url(url).build())
        val explicit = alignExplicitTranslations(lyrics, record)
        if (explicit.isNotEmpty()) return explicit
        val tRaw = ((record["tlyric"] as? JsonObject)?.get("lyric") as? JsonPrimitive)?.contentOrNull.orEmpty()
        val translated = LrcParser.parse(tRaw, "").lines.filter { it.text.isNotBlank() }.take(1500)
        if (translated.isEmpty()) return emptyMap()
        if (!lyrics.synced) {
            return lyrics.lines.withIndex().mapNotNull { (index, line) ->
                if (!line.translation.isNullOrBlank() || line.text.isBlank() || LrcParser.isInterlude(line.text)) null
                else translated.getOrNull(index)?.text?.let { index to it }
            }.toMap()
        }
        return lyrics.lines.withIndex().mapNotNull { (index, line) ->
            if (!line.translation.isNullOrBlank() || line.text.isBlank() || LrcParser.isInterlude(line.text)) return@mapNotNull null
            val nearest = translated.minByOrNull { abs(it.start - line.start) }
                ?.takeIf { abs(it.start - line.start) <= 1500 }
            nearest?.let { index to it.text }
        }.toMap()
    }

    suspend fun find(track: Track, lyrics: Lyrics): Map<Int, String> {
        val titles = lyricTitles(track.title)
        if (titles.isEmpty()) return emptyMap()
        val artist = cleanLyricArtist(track.artist)
        val keys = titles.map(::foldLyricText).filter(String::isNotEmpty).toSet()
        val artistKey = foldLyricText(artist)
        val checked = mutableSetOf<String>()
        var best = emptyMap<Int, String>()
        val missing = lyrics.lines.count { it.text.isNotBlank() && it.translation.isNullOrBlank() }
        for (query in listOf("${titles.first()} $artist".trim(), "${titles.last()} $artist".trim(), titles.last()).distinct()) {
            val search = Request.Builder().url("https://music.163.com/api/search/get/").post(
                FormBody.Builder().add("s", query.take(300)).add("type", "1").add("limit", "10")
                    .add("offset", "0").add("total", "false").build()).build()
            val result = json(search)
            val songs = (result["result"] as? JsonObject)?.get("songs") as? JsonArray ?: continue
            val ranked = songs.mapNotNull { it as? JsonObject }.filter { song ->
                song["name"]?.jsonPrimitive?.contentOrNull?.let(::foldLyricText) in keys
            }.sortedByDescending { song ->
                ((song["artists"] ?: song["ar"]) as? JsonArray).orEmpty().any { item ->
                    (item as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.let(::foldLyricText) == artistKey
                }
            }
            for (song in ranked) {
                val id = song["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: continue
                if (!checked.add(id)) continue
                val url = "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
                    .addQueryParameter("id", id).addQueryParameter("lv", "-1").addQueryParameter("tv", "-1").build()
                val record = json(Request.Builder().url(url).build())
                val aligned = alignExplicitTranslations(lyrics, record)
                if (aligned.size > best.size) best = aligned
                if (best.size >= ceil(missing * .85).toInt() || checked.size >= 3) return best
            }
        }
        return best
    }

    private suspend fun json(request: Request): JsonObject {
        val call = request.newBuilder().header("Referer", "https://music.163.com/").build()
        return client.newCall(call).awaitResponse().use { response ->
            check(response.isSuccessful) { "NetEase HTTP ${response.code}" }
            Json.parseToJsonElement(checkNotNull(response.body).byteStream().readLimited(750_000)
                .toString(Charsets.UTF_8)).jsonObject
        }
    }
}

internal fun alignExplicitTranslations(lyrics: Lyrics, record: JsonObject): Map<Int, String> {
    fun field(key: String) = ((record[key] as? JsonObject)?.get("lyric") as? JsonPrimitive)?.contentOrNull.orEmpty()
    val original = LrcParser.parse(field("lrc"), "").takeIf { it.synced }?.lines?.take(1500) ?: return emptyMap()
    val translated = LrcParser.parse(field("tlyric"), "").takeIf { it.synced }?.lines
        ?.filter { it.text.isNotBlank() }?.take(1500) ?: return emptyMap()
    val translatedTimes = translated.groupBy { it.start }
    val bilingual = original.mapNotNull { line ->
        val key = foldLyricText(line.text)
        if (key.isEmpty()) return@mapNotNull null
        val matches = translatedTimes[line.start] ?: translated.filter { abs(it.start - line.start) <= 500 }
        matches.minByOrNull { abs(it.start - line.start) }?.let { key to it.text }
    }.groupBy({ it.first }, { it.second })
    val output = lyrics.lines.withIndex().mapNotNull { (index, line) ->
        if (!line.translation.isNullOrBlank()) return@mapNotNull null
        val alternatives = bilingual[foldLyricText(line.text)]?.distinct().orEmpty()
        alternatives.singleOrNull()?.let { index to it }
    }.toMap()
    val count = lyrics.lines.count { it.text.isNotBlank() }
    val matched = lyrics.lines.count { foldLyricText(it.text) in bilingual }
    val minimum = minOf(count, maxOf(2, ceil(count * .15).toInt()))
    return output.takeIf { matched >= minimum }.orEmpty()
}
