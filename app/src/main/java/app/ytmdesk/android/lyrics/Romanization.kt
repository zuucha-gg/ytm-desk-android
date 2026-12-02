package app.ytmdesk.android.lyrics

import android.os.Build
import android.os.SystemClock
import app.ytmdesk.android.core.awaitResponse
import app.ytmdesk.android.core.readLimited
import com.atilika.kuromoji.ipadic.Tokenizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private val japaneseDictionary by lazy { Tokenizer() }
private val recentReadings = android.util.LruCache<List<LyricLine>, Map<Int, String>>(4)
private val onlineRomajiCache = android.util.LruCache<String, String>(400)
private val cjkScriptRegex = Regex("[\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}\\p{IsHangul}]")
private val kanaScriptRegex = Regex("[\\p{IsHiragana}\\p{IsKatakana}]")
private val hanScriptRegex = Regex("\\p{IsHan}")
private val hangulScriptRegex = Regex("\\p{IsHangul}")
private val latinRegex = Regex("[A-Za-z]")
private val pinyinToneRegex = Regex("[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜĀÁǍÀĒÉĚÈĪÍǏÌŌÓǑÒŪÚǓÙǕǗǙǛ]")
private val inlineFuriganaRegex = Regex("[\\p{IsHan}]+[（(]([\\p{IsHiragana}\\p{IsKatakana}ー]+)[）)]")
@Volatile private var googleRomajiRetryAfter = 0L

private fun detectSongRomanizeLang(lines: List<LyricLine>): String = when {
    lines.any { kanaScriptRegex.containsMatchIn(it.text) } -> "ja"
    lines.any { hangulScriptRegex.containsMatchIn(it.text) } -> "ko"
    lines.any { hanScriptRegex.containsMatchIn(it.text) } -> "zh-CN"
    else -> "auto"
}

private fun normalizeJapaneseFurigana(text: String): String =
    inlineFuriganaRegex.replace(text) { it.groupValues[1] }

private val romanizeHttp by lazy {
    OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
}

internal suspend fun romanize(lines: List<LyricLine>): Map<Int, String> {
    recentReadings.get(lines)?.let { return it }
    val result = generateReadings(lines)
    recentReadings.put(lines, result)
    return result
}

internal suspend fun romanizeWithOnlineFallback(lines: List<LyricLine>): Map<Int, String> {
    val merged = generateReadings(lines).toMutableMap()
    val songLang = detectSongRomanizeLang(lines)
    val missing = lines.withIndex().filter { (index, line) ->
        line.romanization.isNullOrBlank() &&
            index !in merged &&
            line.text.isNotBlank() &&
            line.text.length <= 400 &&
            cjkScriptRegex.containsMatchIn(line.text)
    }
    if (missing.isEmpty() || SystemClock.elapsedRealtime() < googleRomajiRetryAfter) return merged

    val byText = missing.groupBy { it.value.text }
    withContext(Dispatchers.IO) {
        for (batch in byText.keys.chunked(4)) {
            val fetched = coroutineScope {
                batch.map { text ->
                    async {
                        val cacheKey = "$songLang:$text"
                        onlineRomajiCache.get(cacheKey)?.let { return@async text to it }
                        val prepared = if (songLang == "ja") normalizeJapaneseFurigana(text) else text
                        val rom = runCatching { fetchGoogleRomanization(prepared, songLang) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                        if (!rom.isNullOrBlank()) onlineRomajiCache.put(cacheKey, rom)
                        text to rom
                    }
                }.awaitAll()
            }
            fetched.forEach { (text, rom) ->
                if (!rom.isNullOrBlank()) {
                    byText[text].orEmpty().forEach { merged[it.index] = rom }
                }
            }
        }
    }
    return merged
}

private suspend fun fetchGoogleRomanization(text: String, sourceLang: String = "auto"): String? {
    if (SystemClock.elapsedRealtime() < googleRomajiRetryAfter) return null
    val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
        .addQueryParameter("client", "gtx")
        .addQueryParameter("sl", sourceLang)
        .addQueryParameter("tl", "en")
        .addQueryParameter("dt", "rm")
        .addQueryParameter("q", text)
        .build()
    return romanizeHttp.newCall(Request.Builder().url(url).build()).awaitResponse().use { reply ->
        if (reply.code == 429) {
            googleRomajiRetryAfter = SystemClock.elapsedRealtime() + 120_000L
            return@use null
        }
        if (!reply.isSuccessful) return@use null
        val raw = checkNotNull(reply.body).byteStream().readLimited(80_000).toString(Charsets.UTF_8)
        parseGoogleRomanization(raw, text, sourceLang)
    }
}

internal fun parseGoogleRomanization(raw: String, sourceText: String, sourceLang: String = "auto"): String? {
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return null
    val sentences = root.firstOrNull() as? JsonArray ?: return null
    val joined = sentences.mapNotNull { segment ->
        val arr = segment as? JsonArray ?: return@mapNotNull null
        // arr[3] is strictly the source-text romanization; never fall back to arr[2] (target English).
        val rom = (arr.getOrNull(3) as? JsonPrimitive)?.contentOrNull
        rom?.trim()?.takeIf { it.isNotEmpty() }
    }.joinToString(" ").trim()
    if (joined.isEmpty() || joined == sourceText) return null
    if (!latinRegex.containsMatchIn(joined) || cjkScriptRegex.containsMatchIn(joined)) return null
    if ((sourceLang == "ja" || sourceLang == "ko") && pinyinToneRegex.containsMatchIn(joined)) return null
    return joined
}

private suspend fun generateReadings(lines: List<LyricLine>): Map<Int, String> = withContext(Dispatchers.Default) {
    val cyrillic = Regex("[\\p{IsCyrillic}]")
    if (Build.VERSION.SDK_INT < 29) {
        return@withContext if (lines.any { cyrillic.containsMatchIn(it.text) }) {
            buildMap {
                lines.forEachIndexed { index, line ->
                    if (line.romanization.isNullOrBlank() && cyrillic.containsMatchIn(line.text)) {
                        val tr = transliterateCyrillic(line.text)
                        if (tr != line.text) put(index, tr)
                    }
                }
            }
        } else emptyMap()
    }
    val kana = Regex("[\\p{IsHiragana}\\p{IsKatakana}]")
    val han = Regex("\\p{IsHan}")
    val hangul = Regex("\\p{IsHangul}")
    val devanagari = Regex("[\\u0900-\\u097F\\u0980-\\u09FF\\u0B80-\\u0BFF]")
    val japanese = lines.any { kana.containsMatchIn(it.text) }
    val hasKorean = lines.any { hangul.containsMatchIn(it.text) }
    val hasCyrillic = lines.any { cyrillic.containsMatchIn(it.text) }
    val hasIndic = lines.any { devanagari.containsMatchIn(it.text) }
    val transform = when {
        japanese -> "Katakana-Latin"
        hasKorean -> "Hangul-Latin"
        lines.any { han.containsMatchIn(it.text) } -> "Han-Latin"
        hasCyrillic -> "Cyrillic-Latin"
        hasIndic -> "Devanagari-Latin; Bengali-Latin; Tamil-Latin; Any-Latin"
        else -> return@withContext emptyMap()
    }
    val converter = try { android.icu.text.Transliterator.getInstance(transform) }
    catch (_: IllegalArgumentException) {
        if (hasCyrillic) {
            return@withContext buildMap {
                lines.forEachIndexed { index, line ->
                    if (line.romanization.isNullOrBlank() && cyrillic.containsMatchIn(line.text)) {
                        val tr = transliterateCyrillic(line.text)
                        if (tr != line.text) put(index, tr)
                    }
                }
            }
        }
        return@withContext emptyMap()
    }
    val toKatakana = if (japanese) android.icu.text.Transliterator.getInstance("Hiragana-Katakana") else null
    buildMap {
        lines.forEachIndexed { index, line ->
            currentCoroutineContext().ensureActive()
            if (!line.romanization.isNullOrBlank() || line.text.isBlank()) return@forEachIndexed
            if (hasKorean && !japanese && han.containsMatchIn(line.text)) return@forEachIndexed
            val normalized = if (japanese) normalizeJapaneseFurigana(line.text) else line.text
            val reading = if (japanese && han.containsMatchIn(normalized)) synchronized(japaneseDictionary) {
                japaneseDictionary.tokenize(normalized).joinToString(" ") { token ->
                    token.reading.takeUnless { it.isNullOrBlank() || it == "*" } ?: token.surface
                }
            } else normalized
            val roman = converter.transliterate(toKatakana?.transliterate(reading) ?: reading).trim()
            if (roman != line.text && !kana.containsMatchIn(roman) && !han.containsMatchIn(roman) && !hangul.containsMatchIn(roman) && !cyrillic.containsMatchIn(roman)) put(index, roman)
        }
    }
}

internal fun transliterateCyrillic(text: String): String {
    val map = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch",
        'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
        'і' to "i", 'ї' to "yi", 'є' to "ye", 'ґ' to "g",
    )
    return buildString(text.length) {
        for (ch in text) {
            val lower = ch.lowercaseChar()
            val rep = map[lower]
            if (rep == null) append(ch)
            else if (ch.isUpperCase() && rep.isNotEmpty()) append(rep.replaceFirstChar { it.uppercaseChar() })
            else append(rep)
        }
    }
}
