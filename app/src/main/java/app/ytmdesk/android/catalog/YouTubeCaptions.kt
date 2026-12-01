package app.ytmdesk.android.catalog

import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import kotlinx.serialization.json.*
import java.util.Locale

internal object YouTubeCaptions {
    data class Track(val language: String, val url: String)

    fun manualTracks(root: JsonObject, videoId: String): List<Track> {
        if ((root["videoDetails"] as? JsonObject)?.get("videoId")?.jsonPrimitive?.contentOrNull != videoId) return emptyList()
        val captions = root["captions"] as? JsonObject ?: return emptyList()
        val renderer = captions["playerCaptionsTracklistRenderer"] as? JsonObject ?: return emptyList()
        return (renderer["captionTracks"] as? JsonArray).orEmpty().mapNotNull { value ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val language = row["languageCode"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (!language.matches(Regex("[A-Za-z0-9-]{1,30}"))) return@mapNotNull null
            if (row["kind"]?.jsonPrimitive?.contentOrNull == "asr" ||
                row["vssId"]?.jsonPrimitive?.contentOrNull?.startsWith("a.") == true) return@mapNotNull null
            val raw = row["baseUrl"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val url = runCatching { URLBuilder(raw) }.getOrNull() ?: return@mapNotNull null
            val host = url.host.lowercase(Locale.ROOT)
            if (url.protocol != URLProtocol.HTTPS || (host != "youtube.com" && !host.endsWith(".youtube.com"))) return@mapNotNull null
            url.parameters.set("fmt", "json3")
            Track(language, url.buildString())
        }.distinctBy { it.language }.take(4)
    }

    fun parse(raw: String): String {
        val events = (Json.parseToJsonElement(raw).jsonObject["events"] as? JsonArray).orEmpty()
        return events.take(1500).mapNotNull { value ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val start = row["tStartMs"]?.jsonPrimitive?.longOrNull?.takeIf { it in 0..86_400_000 } ?: return@mapNotNull null
            val segments = row["segs"] as? JsonArray ?: return@mapNotNull null
            val text = segments.joinToString("") {
                ((it as? JsonObject)?.get("utf8") as? JsonPrimitive)?.contentOrNull.orEmpty()
            }.replace(Regex("\\s+"), " ").trim().trim('♪', '♫', ' ').take(8000)
            if (text.isEmpty()) return@mapNotNull null
            "[%02d:%02d.%03d]%s".format(Locale.ROOT, start / 60_000, start / 1000 % 60, start % 1000, text)
        }.joinToString("\n")
    }
}
