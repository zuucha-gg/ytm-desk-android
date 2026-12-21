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
import java.text.Normalizer
import java.util.concurrent.TimeUnit

private val japaneseDictionary by lazy { Tokenizer() }
private val recentReadings = android.util.LruCache<List<LyricLine>, Map<Int, String>>(4)
private val onlineRomajiCache = android.util.LruCache<String, String>(400)
private val cjkScriptRegex = Regex("[\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}\\p{IsHangul}]")
private val kanaScriptRegex = Regex("[\\p{IsHiragana}\\p{IsKatakana}]")
private val hanScriptRegex = Regex("\\p{IsHan}")
private val hangulScriptRegex = Regex("\\p{IsHangul}")
private val latinRegex = Regex("[A-Za-z]")
private val pinyinToneRegex = Regex("[áǎàéěèíǐìóǒòúǔùǖǘǚǜÁǍÀÉĚÈÍǏÌÓǑÒÚǓÙǕǗǙǛ]")
private val inlineFuriganaRegex = Regex("[\\p{IsHan}]+[（(]([\\p{IsHiragana}\\p{IsKatakana}ー]+)[）)]")
@Volatile private var googleRomajiRetryAfter = 0L

private fun normalizeForRomanization(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC)

private fun detectSongRomanizeLang(lines: List<LyricLine>): String = when {
    lines.any { kanaScriptRegex.containsMatchIn(normalizeForRomanization(it.text)) } -> "ja"
    lines.any { hangulScriptRegex.containsMatchIn(it.text) } -> "ko"
    lines.any { hanScriptRegex.containsMatchIn(normalizeForRomanization(it.text)) } -> "zh-CN"
    else -> "auto"
}

private fun hasUsableRomanization(line: LyricLine, isJapaneseSong: Boolean): Boolean {
    val existing = line.romanization?.trim()
    if (existing.isNullOrEmpty()) return false
    if (isJapaneseSong && pinyinToneRegex.containsMatchIn(existing)) return false
    return true
}

private val futariRegex = Regex("(?<![一二三四五六七八九十百千万0-9])二人")
private val hitoriRegex = Regex("(?<![一二三四五六七八九十百千万0-9])一人")

private fun normalizeJapaneseFurigana(text: String): String {
    val nfkc = normalizeForRomanization(text)
    val noFurigana = inlineFuriganaRegex.replace(nfkc) { it.groupValues[1] }
    return hitoriRegex.replace(futariRegex.replace(noFurigana, "ふたり"), "ひとり")
}

internal fun kanaToRomaji(input: String): String {
    if (input.isEmpty()) return ""
    // Convert Hiragana to Katakana first so a single Hepburn table handles both
    val kata = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                in '\u3041'..'\u3096' -> append((ch.code + 0x60).toChar())
                else -> append(ch)
            }
        }
    }
    val out = StringBuilder(kata.length * 2)
    var i = 0
    while (i < kata.length) {
        val ch = kata[i]
        // Small tsu (geminate consonant)
        if (ch == 'ッ' && i + 1 < kata.length) {
            val nextPair = if (i + 2 < kata.length) kata.substring(i + 1, i + 3) else ""
            val nextRom = KATA_DIGRAPHS[nextPair] ?: KATA_MONOGRAPHS[kata[i + 1]]
            if (!nextRom.isNullOrEmpty() && nextRom[0].isLetter()) {
                val c = nextRom[0]
                out.append(if (c == 'c') 't' else c)
            }
            i++
            continue
        }
        // Long vowel mark ー
        if (ch == 'ー') {
            val prev = out.lastOrNull()
            if (prev != null && prev in "aeiou") out.append(prev)
            i++
            continue
        }
        if (i + 1 < kata.length) {
            val pair = kata.substring(i, i + 2)
            val mapped = KATA_DIGRAPHS[pair]
            if (mapped != null) {
                out.append(mapped)
                i += 2
                continue
            }
        }
        val single = KATA_MONOGRAPHS[ch]
        if (single != null) {
            out.append(single)
        } else {
            out.append(ch)
        }
        i++
    }
    return out.toString().replace(Regex("\\s+"), " ").trim()
}

private val KATA_DIGRAPHS = mapOf(
    "キャ" to "kya", "キュ" to "kyu", "キョ" to "kyo",
    "シャ" to "sha", "シュ" to "shu", "ショ" to "sho",
    "チャ" to "cha", "チュ" to "chu", "チョ" to "cho",
    "ニャ" to "nya", "ニュ" to "nyu", "ニョ" to "nyo",
    "ヒャ" to "hya", "ヒュ" to "hyu", "ヒョ" to "hyo",
    "ミャ" to "mya", "ミュ" to "myu", "ミョ" to "myo",
    "リャ" to "rya", "リュ" to "ryu", "リョ" to "ryo",
    "ギャ" to "gya", "ギュ" to "gyu", "ギョ" to "gyo",
    "ジャ" to "ja", "ジュ" to "ju", "ジョ" to "jo",
    "ヂャ" to "ja", "ヂュ" to "ju", "ヂョ" to "jo",
    "ビャ" to "bya", "ビュ" to "byu", "ビョ" to "byo",
    "ピャ" to "pya", "ピュ" to "pyu", "ピョ" to "pyo",
    "ティ" to "ti", "ディ" to "di", "トゥ" to "tu", "ドゥ" to "du",
    "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo",
    "ウィ" to "wi", "ウェ" to "we", "ウォ" to "wo",
    "ヴァ" to "va", "ヴィ" to "vi", "ヴェ" to "ve", "ヴォ" to "vo",
    "シェ" to "she", "ジェ" to "je", "チェ" to "che", "ツァ" to "tsa",
)

private val KATA_MONOGRAPHS = mapOf(
    'ア' to "a", 'イ' to "i", 'ウ' to "u", 'エ' to "e", 'オ' to "o",
    'カ' to "ka", 'キ' to "ki", 'ク' to "ku", 'ケ' to "ke", 'コ' to "ko",
    'サ' to "sa", 'シ' to "shi", 'ス' to "su", 'セ' to "se", 'ソ' to "so",
    'タ' to "ta", 'チ' to "chi", 'ツ' to "tsu", 'テ' to "te", 'ト' to "to",
    'ナ' to "na", 'ニ' to "ni", 'ヌ' to "nu", 'ネ' to "ne", 'ノ' to "no",
    'ハ' to "ha", 'ヒ' to "hi", 'フ' to "fu", 'ヘ' to "he", 'ホ' to "ho",
    'マ' to "ma", 'ミ' to "mi", 'ム' to "mu", 'メ' to "me", 'モ' to "mo",
    'ヤ' to "ya", 'ユ' to "yu", 'ヨ' to "yo",
    'ラ' to "ra", 'リ' to "ri", 'ル' to "ru", 'レ' to "re", 'ロ' to "ro",
    'ワ' to "wa", 'ヰ' to "wi", 'ヱ' to "we", 'ヲ' to "wo", 'ン' to "n",
    'ガ' to "ga", 'ギ' to "gi", 'グ' to "gu", 'ゲ' to "ge", 'ゴ' to "go",
    'ザ' to "za", 'ジ' to "ji", 'ズ' to "zu", 'ゼ' to "ze", 'ゾ' to "zo",
    'ダ' to "da", 'ヂ' to "ji", 'ヅ' to "zu", 'デ' to "de", 'ド' to "do",
    'バ' to "ba", 'ビ' to "bi", 'ブ' to "bu", 'ベ' to "be", 'ボ' to "bo",
    'パ' to "pa", 'ピ' to "pi", 'プ' to "pu", 'ペ' to "pe", 'ポ' to "po",
    'ァ' to "a", 'ィ' to "i", 'ゥ' to "u", 'ェ' to "e", 'ォ' to "o",
    'ャ' to "ya", 'ュ' to "yu", 'ョ' to "yo", 'ヴ' to "vu", 'ヮ' to "wa",
)

internal fun romanizeJapaneseLine(text: String): String? {
    val normalized = normalizeJapaneseFurigana(text).trim()
    if (normalized.isEmpty() || LrcParser.isInterlude(normalized)) return null
    val reading = synchronized(japaneseDictionary) {
        japaneseDictionary.tokenize(normalized).joinToString(" ") { token ->
            token.reading.takeUnless { it.isNullOrBlank() || it == "*" } ?: token.surface
        }
    }
    val romaji = kanaToRomaji(reading)
    if (romaji.isEmpty() || romaji == normalized) return null
    if (kanaScriptRegex.containsMatchIn(romaji) || hanScriptRegex.containsMatchIn(romaji)) return null
    if (pinyinToneRegex.containsMatchIn(romaji)) return null
    return romaji
}

internal fun romanizeJapaneseSong(lines: List<LyricLine>): Map<Int, String> {
    if (detectSongRomanizeLang(lines) != "ja") return emptyMap()
    return buildMap {
        lines.forEachIndexed { index, line ->
            if (hasUsableRomanization(line, isJapaneseSong = true)) return@forEachIndexed
            if (line.text.isBlank() || LrcParser.isInterlude(line.text)) return@forEachIndexed
            romanizeJapaneseLine(line.text)?.let { put(index, it) }
        }
    }
}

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
    val isJapaneseSong = songLang == "ja"
    val missing = lines.withIndex().filter { (index, line) ->
        !hasUsableRomanization(line, isJapaneseSong) &&
            index !in merged &&
            line.text.isNotBlank() &&
            line.text.length <= 400 &&
            cjkScriptRegex.containsMatchIn(normalizeForRomanization(line.text))
    }
    if (missing.isEmpty() || SystemClock.elapsedRealtime() < googleRomajiRetryAfter) return merged

    val byText = missing.groupBy { normalizeForRomanization(it.value.text) }
    withContext(Dispatchers.IO) {
        for (batch in byText.keys.chunked(4)) {
            val fetched = coroutineScope {
                batch.map { text ->
                    async {
                        val cacheKey = "$songLang:$text"
                        onlineRomajiCache.get(cacheKey)?.let { return@async text to it }
                        val prepared = if (isJapaneseSong) normalizeJapaneseFurigana(text) else text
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
    val songLang = detectSongRomanizeLang(lines)
    // Song-level Japanese lock: handles ALL lines (including pure-Kanji & Kangxi radicals) via Kuromoji + Hepburn
    // on all API levels and never falls back to Chinese Pinyin.
    if (songLang == "ja") {
        return@withContext buildMap {
            lines.forEachIndexed { index, line ->
                currentCoroutineContext().ensureActive()
                if (hasUsableRomanization(line, isJapaneseSong = true) || line.text.isBlank() || LrcParser.isInterlude(line.text)) {
                    return@forEachIndexed
                }
                romanizeJapaneseLine(line.text)?.let { put(index, it) }
            }
        }
    }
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
    val hasKorean = lines.any { hangul.containsMatchIn(it.text) }
    val hasCyrillic = lines.any { cyrillic.containsMatchIn(it.text) }
    val hasIndic = lines.any { devanagari.containsMatchIn(it.text) }
    val transform = when {
        hasKorean -> "Hangul-Latin"
        lines.any { han.containsMatchIn(normalizeForRomanization(it.text)) } -> "Han-Latin"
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
    buildMap {
        lines.forEachIndexed { index, line ->
            currentCoroutineContext().ensureActive()
            if (!line.romanization.isNullOrBlank() || line.text.isBlank() || LrcParser.isInterlude(line.text)) return@forEachIndexed
            if (hasKorean && han.containsMatchIn(line.text)) return@forEachIndexed
            val normalized = normalizeForRomanization(line.text)
            val roman = converter.transliterate(normalized).trim()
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
