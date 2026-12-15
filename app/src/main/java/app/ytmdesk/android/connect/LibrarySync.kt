package app.ytmdesk.android.connect

import android.content.Context
import app.ytmdesk.android.lyrics.LyricsSources
import app.ytmdesk.android.lyrics.TimedWord
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object LibrarySync {
    private val video = Regex("[A-Za-z0-9_-]{11}")
    private fun words(list: List<TimedWord>) = JSONArray().also { rows ->
        for (w in list) rows.put(JSONObject().put("start", w.start / 1000.0)
            .put("end", (w.end ?: w.start) / 1000.0).put("text", w.text))
    }

    fun favorites(pins: List<String>): String {
        val rows = JSONArray()
        for (pin in pins) {
            if (!pin.startsWith("track:")) continue
            val parts = pin.removePrefix("track:").split('|')
            if (!video.matches(parts.first())) continue
            rows.put(JSONObject().put("id", parts.first()).put("title", parts.getOrNull(1).orEmpty().take(100))
                .put("detail", parts.getOrNull(2).orEmpty().take(80)))
            if (rows.length() >= 500) break
        }
        return rows.toString()
    }

    fun merge(pins: List<String>, items: JSONArray): List<String> {
        val seen = pins.map { it.substringBefore('|') }.toMutableSet()
        val out = pins.toMutableList()
        for (i in 0 until items.length()) {
            val song = items.optJSONObject(i) ?: continue
            val id = song.optString("id")
            if (!video.matches(id) || !seen.add("track:$id")) continue
            fun label(key: String) = song.optString(key).replace(Regex("[|\\r\\n]")," ").take(160)
            out.add("track:$id|${label("title")}|${label("detail")}|https://i.ytimg.com/vi/$id/hqdefault.jpg")
        }
        return out
    }

    suspend fun upload(context: Context, host: String, send: suspend (String, String) -> Unit) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("lyrics_sent", Context.MODE_PRIVATE)
        val folder = File(context.filesDir, "lyrics")
        var count = 0
        for (file in folder.listFiles().orEmpty()) {
            ensureActive()
            val id = file.nameWithoutExtension
            if (file.extension != "json" || !video.matches(id) || file.length() !in 1L..2_000_000L) continue
            val stamp = "${file.lastModified()}:${file.length()}"
            val k = "$host:$id"
            if (prefs.getString(k, null) == stamp) continue
            val payload = runCatching {
                val src = JSONObject(file.readText())
                val key = src.optString("key")
                if (key.startsWith("pc-cache:")) return@runCatching null
                val lyrics = LyricsSources.candidate(key, src.optString("raw"), src.optString("source"))?.lyrics ?: return@runCatching null
                if (lyrics.lines.size !in 1..1500) return@runCatching null
                val rows = JSONArray()
                for (line in lyrics.lines) rows.put(JSONObject().put("time", line.start / 1000.0)
                    .put("text", line.text).put("translation",line.translation.orEmpty())
                    .put("romanization", line.romanization.orEmpty()).put("words",words(line.words))
                    .put("romanizationWords",words(line.romanizationWords)).put("voice",line.voice).put("background",line.background))
                JSONObject().put("title", src.optString("title")).put("detail",src.optString("artist"))
                    .put("synced",lyrics.synced).put("name",lyrics.source).put("lines",rows).toString()
            }.getOrNull() ?: continue
            if (payload.toByteArray().size > 480_000) continue
            send(id, payload)
            prefs.edit().putString(k,stamp).apply()
            count++
        }
        count
    }
}
