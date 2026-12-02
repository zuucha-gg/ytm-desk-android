package app.ytmdesk.android.catalog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object OriginalTitleResolver {
    private const val PREFS_NAME = "original_titles_v1"
    private const val MAX_PERSISTED = 4000
    private val idRegex = Regex("^[A-Za-z0-9_-]{11}$")
    private val mvTagRegex = Regex(
        "(?i)\\s*[\\[(【（]([^\\])】）]*(?:official|music video|lyric|audio|\\bmv\\b|\\bpv\\b|\\bcover\\b|カバー|歌詞|歌词|公式)[^\\])】）]*)[\\])】）]",
    )
    private val cache = ConcurrentHashMap<String, String>()
    private val loaded = AtomicBoolean(false)

    private fun ensureLoaded(context: Context) {
        if (loaded.compareAndSet(false, true)) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.all.forEach { (k, v) ->
                    if (v is String && v.isNotBlank()) cache[k] = v
                }
            }
        }
    }

    private fun normCmp(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun cleanOriginal(raw: String, artist: String): String {
        var s = raw
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .trim()
        val artistClean = artist.trim()
            .split('•', '·').firstOrNull().orEmpty().trim()
            .replace(Regex("(?i)\\s*-\\s*Topic$|VEVO$"), "").trim()
        if (artistClean.isNotBlank()) {
            for (sep in listOf(" - ", " / ", " – ", " — ")) {
                val prefix = "$artistClean$sep"
                if (s.startsWith(prefix, ignoreCase = true)) {
                    val rest = s.substring(prefix.length).trim()
                    if (rest.isNotBlank()) {
                        s = rest
                        break
                    }
                }
            }
        }
        s = mvTagRegex.replace(s, " ").trim()
        for (sep in listOf(" - Official", " - Music Video", " - Lyrics", " - Audio", " - MV", " - PV", " | Official")) {
            val idx = s.indexOf(sep, ignoreCase = true)
            if (idx > 0) s = s.substring(0, idx).trim()
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    fun formatBilingualTitle(original: String, localized: String, artist: String = ""): String {
        val loc = localized.trim()
        if (loc.isEmpty()) return original.trim()
        if (loc.startsWith("(") && loc.contains(") - ")) return loc
        val orig = cleanOriginal(original, artist)
        if (orig.isEmpty()) return loc
        val nOrig = normCmp(orig)
        val nLoc = normCmp(loc)
        if (nOrig.isEmpty() || nOrig == nLoc) return loc
        val origNonAscii = orig.any { it.code > 127 }
        val locNonAscii = loc.any { it.code > 127 }
        if (origNonAscii == locNonAscii && (nOrig.contains(nLoc) || nLoc.contains(nOrig))) {
            return loc
        }
        return "($orig) - $loc"
    }

    fun applyCachedTitle(context: Context, trackId: String, localized: String, artist: String = ""): String {
        if (!idRegex.matches(trackId) || localized.isBlank()) return localized
        ensureLoaded(context)
        val orig = cache[trackId] ?: return localized
        return formatBilingualTitle(orig, localized, artist)
    }

    fun applyCached(context: Context, track: Track): Track {
        val formatted = applyCachedTitle(context, track.id, track.title, track.artist)
        return if (formatted != track.title) track.copy(title = formatted) else track
    }

    suspend fun resolve(context: Context, trackId: String): String? {
        if (!idRegex.matches(trackId)) return null
        ensureLoaded(context)
        cache[trackId]?.let { return it }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$trackId&format=json")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 3000
                conn.readTimeout = 3000
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader().readText()
                    val title = JSONObject(body).optString("title", "").trim()
                    if (title.isBlank() || title == trackId) null else title
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        } ?: return null
        cache[trackId] = fetched
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.all.size < MAX_PERSISTED) {
                prefs.edit().putString(trackId, fetched).apply()
            }
        }
        return fetched
    }
}
