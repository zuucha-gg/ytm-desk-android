package app.ytmdesk.android.lyrics

import java.text.Normalizer

data class TimedWord(val start: Long, val text: String, val end: Long? = null)
data class LyricLine(val start: Long, val text: String, val words: List<TimedWord> = emptyList(), val end: Long? = null,
    val translation: String? = null, val romanization: String? = null,
    val translationWords: List<TimedWord> = emptyList(), val romanizationWords: List<TimedWord> = emptyList(),
    val voice: String = "", val background: Boolean = false)
data class Lyrics(val source: String, val lines: List<LyricLine>, val synced: Boolean, val instrumental: Boolean = false)

object LrcParser {
    private val lineTime = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val wordTime = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val voiceTag = Regex("^(?:v(\\d+)|bg):", RegexOption.IGNORE_CASE)
    private val bracketBg = Regex("^\\[bg:(.*)]$", RegexOption.IGNORE_CASE)
    private fun millis(match: MatchResult): Long {
        val (minutes, seconds, fraction) = match.destructured
        return minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').take(3).toLong()
    }
    private val creditPrefix = Regex(
        "^(?:作[词詞曲]|填[词詞]|谱曲|譜曲|[词詞曲歌唄唱]|[编編]曲|演唱|原唱|翻唱|歌手|主唱|和[声聲]|伴唱|制作人?|製作人?|[监監]制|混音|母[带帶]|[录錄]音|[统統][筹籌]|企[划劃]|出品|[发發]行|吉他|[贝貝]斯|鼓手?|弦[乐樂]|[钢鋼]琴|[词詞]曲|翻[译譯]|校[对對]|[时時][间間][轴軸]|LRC制作|歌[词詞]制作|OP|SP|Lyrics?(?:\\s+by)?|Composed(?:\\s+by)?|Arranged(?:\\s+by)?|Written(?:\\s+by)?|Produced(?:\\s+by)?|Vocals?|Music|Lyricist|Composer|Arranger|Mix(?:ing)?|Master(?:ing)?)\\s*[:：]",
        RegexOption.IGNORE_CASE,
    )
    private val interludeWord = Regex(
        "^(?:[间間]奏中?|前奏|尾奏|[纯純]音[乐樂](?:[，,\\s]*[请請]欣[赏賞])?|此歌曲[为為][没沒]有填[词詞]的[纯純]音[乐樂].*|伴奏|音[乐樂]|music|instrumental|interlude|intro|outro|solo|guitar\\s+solo|piano\\s+solo|break)$",
        RegexOption.IGNORE_CASE,
    )
    private val outerDecor = Regex("^[\\s\\[\\]()【】（）<>《》♪♫♬🎵🎶~～\\-–—·•.…*/\\\\|]+|[\\s\\[\\]()【】（）<>《》♪♫♬🎵🎶~～\\-–—·•.…*/\\\\|]+$")
    private val hasLetterOrDigit = Regex("[\\p{L}\\p{N}]")
    private val kanaRegex = Regex("[\\u3040-\\u30FF]")
    private val pinyinToneRegex = Regex("[áǎàéěèíǐìóǒòúǔùǖǘǚǜÁǍÀÉĚÈÍǏÌÓǑÒÚǓÙǕǗǙǛ]")

    internal const val INTERLUDE_MARK = "♪ ♪ ♪"
    private const val INTRO_GAP_MS = 8_000L
    private const val WORD_GAP_MS = 7_000L
    private const val WORD_GAP_OFFSET_MS = 800L
    private const val LINE_GAP_MS = 14_000L
    private const val LINE_GAP_MAX_OFFSET_MS = 6_500L

    internal fun isInterlude(text: String): Boolean = text.trim() == INTERLUDE_MARK

    internal fun normalizeText(text: String): String {
        if (text.isEmpty()) return text
        // Fast-path: only invoke NFKC when Kangxi radicals / compatibility CJK ideographs are present
        val needsNormalize = text.any { ch ->
            ch in '\u2F00'..'\u2FDF' || ch in '\u2E80'..'\u2EFF' || ch in '\uF900'..'\uFAFF'
        }
        return if (needsNormalize) Normalizer.normalize(text, Normalizer.Form.NFKC) else text
    }

    internal fun sanitizeJapaneseLines(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        val normalized = lines.map { line ->
            val cleanText = normalizeText(line.text)
            val cleanWords = if (line.words.isEmpty()) line.words else line.words.map { w ->
                val wt = normalizeText(w.text)
                if (wt === w.text) w else w.copy(text = wt)
            }
            if (cleanText === line.text && cleanWords === line.words) line
            else line.copy(text = cleanText, words = cleanWords)
        }
        val isJapanese = normalized.any { kanaRegex.containsMatchIn(it.text) }
        if (!isJapanese) return normalized
        return normalized.map { line ->
            val rom = line.romanization
            if (rom != null && pinyinToneRegex.containsMatchIn(rom)) {
                line.copy(romanization = null, romanizationWords = emptyList())
            } else {
                line
            }
        }
    }

    internal fun cleanLines(rawLines: List<LyricLine>, synced: Boolean = true): List<LyricLine> {
        if (rawLines.isEmpty()) return rawLines
        val sanitized = sanitizeJapaneseLines(rawLines)
        if (!synced) return sanitized
        val cleaned = mutableListOf<LyricLine>()
        for (line in sanitized) {
            val raw = line.text.trim()
            val stripped = raw.replace(outerDecor, "").trim()
            if (raw.isEmpty() || stripped.isEmpty() || !hasLetterOrDigit.containsMatchIn(stripped) || interludeWord.matches(stripped)) {
                if (cleaned.lastOrNull()?.text != INTERLUDE_MARK) {
                    cleaned += LyricLine(start = line.start, text = INTERLUDE_MARK)
                }
                continue
            }
            if (creditPrefix.containsMatchIn(stripped)) continue
            cleaned += line
        }
        while (cleaned.size > 1 && cleaned.last().text == INTERLUDE_MARK) {
            cleaned.removeAt(cleaned.lastIndex)
        }
        if (cleaned.none { !isInterlude(it.text) }) return sanitized

        val out = mutableListOf<LyricLine>()
        val first = cleaned.first()
        if (!isInterlude(first.text) && first.start >= INTRO_GAP_MS) {
            out += LyricLine(start = 0L, text = INTERLUDE_MARK)
        }
        for (i in cleaned.indices) {
            val cur = cleaned[i]
            if (isInterlude(cur.text) && out.lastOrNull()?.text == INTERLUDE_MARK) continue
            out += cur
            val next = cleaned.getOrNull(i + 1) ?: continue
            if (isInterlude(cur.text) || isInterlude(next.text)) continue

            val explicitEnd = cur.end ?: cur.words.lastOrNull()?.let { it.end ?: it.start }
            val interludeAt = if (explicitEnd != null && explicitEnd >= cur.start) {
                val gap = next.start - explicitEnd
                if (gap >= WORD_GAP_MS) explicitEnd + WORD_GAP_OFFSET_MS else null
            } else {
                val gap = next.start - cur.start
                if (gap >= LINE_GAP_MS) cur.start + minOf(LINE_GAP_MAX_OFFSET_MS, (gap * 0.35).toLong()) else null
            }
            if (interludeAt != null && interludeAt > cur.start && interludeAt < next.start && out.lastOrNull()?.text != INTERLUDE_MARK) {
                out += LyricLine(start = interludeAt, text = INTERLUDE_MARK)
            }
        }
        while (out.size > 1 && out.last().text == INTERLUDE_MARK) {
            out.removeAt(out.lastIndex)
        }
        return if (out.any { !isInterlude(it.text) }) out else sanitized
    }

    fun parse(raw: String, source: String): Lyrics {
        val offset = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val lines = mutableListOf<LyricLine>()
        for (line in raw.removePrefix("\uFEFF").lineSequence()) {
            val stamps = lineTime.findAll(line).toList()
            if (stamps.isEmpty()) continue
            var body = line.substring(stamps.last().range.last + 1).trim()
            var voice = ""
            var isBg = false
            bracketBg.matchEntire(body)?.let { match ->
                isBg = true
                body = match.groupValues[1].trim()
            } ?: voiceTag.find(body)?.let { match ->
                val rawTag = match.value.lowercase()
                if (rawTag == "bg:") isBg = true
                else voice = "v${match.groupValues[1]}"
                body = body.substring(match.range.last + 1).trim()
            }
            val marks = wordTime.findAll(body).toList()
            val words = marks.mapIndexedNotNull { i, mark ->
                val text = body.substring(mark.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: body.length)
                text.takeIf { it.isNotEmpty() }?.let { TimedWord(millis(mark) + offset, it, marks.getOrNull(i + 1)?.let { next -> millis(next) + offset }) }
            }
            val text = body.replace(wordTime, "").trim()
            stamps.forEach { stamp ->
                lines += LyricLine(
                    start = millis(stamp) + offset,
                    text = text,
                    words = if (stamps.size == 1) words else emptyList(),
                    voice = voice,
                    background = isBg,
                )
            }
        }
        if (lines.isNotEmpty()) return Lyrics(source, cleanLines(lines.sortedBy { it.start }, synced = true), true)
        val plain = raw.lineSequence().filter { it.isNotBlank() && !it.trim().matches(Regex("\\[[a-zA-Z]+:.*]")) }
            .map { LyricLine(0, it.trim()) }.toList()
        return Lyrics(source, cleanLines(plain, synced = false), false)
    }
    fun activeIndex(lines: List<LyricLine>, position: Long): Int {
        var low = 0; var high = lines.lastIndex; var found = -1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (lines[middle].start <= position) { found = middle; low = middle + 1 } else high = middle - 1
        }
        return found
    }
    fun sweep(line: LyricLine, position: Long, end: Long): Float = sweep(line.words, position, line.end ?: end)
    fun sweep(words: List<TimedWord>, position: Long, end: Long): Float {
        if (words.isEmpty()) return 0f
        var complete = 0f
        val total = words.sumOf { it.text.length }.coerceAtLeast(1)
        words.forEachIndexed { index, word ->
            val until = word.end ?: words.getOrNull(index + 1)?.start ?: end
            val progress = ((position - word.start).toFloat() / (until - word.start).coerceAtLeast(1)).coerceIn(0f, 1f)
            complete += word.text.length * progress
        }
        return (complete / total).coerceIn(0f, 1f)
    }
}
