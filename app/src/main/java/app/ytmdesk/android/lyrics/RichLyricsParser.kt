package app.ytmdesk.android.lyrics

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.util.Base64
import java.util.zip.Inflater
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.*
import kotlin.math.roundToLong

object RichLyricsParser {
    fun parse(value: String, source: String): Lyrics {
        require(value.length <= 2_000_000)
        val raw = if (value.trimStart().startsWith("{")) runCatching {
            val row = Json.parseToJsonElement(value).jsonObject
            row["lyrics"]?.jsonPrimitive?.contentOrNull ?: row["ttml"]?.jsonPrimitive?.contentOrNull ?: value
        }.getOrDefault(value) else value
        return when {
            Regex("<(?:[A-Za-z]+:)?tt(?:\\s|>)").containsMatchIn(raw) -> ttml(raw, source)
            Regex("(?m)^\\[\\d+,\\d+]<\\d+,\\d+,\\d+>").containsMatchIn(raw) -> krc(raw, source)
            raw.contains("LyricContent=") || Regex("(?m)^\\[\\d+,\\d+]").containsMatchIn(raw) -> qrc(raw, source)
            else -> LrcParser.parse(raw, source)
        }
    }
    private fun document(raw: String): org.w3c.dom.Document {
        require(!raw.contains("<!DOCTYPE", true) && !raw.contains("<!ENTITY", true))
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        return factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> InputSource(StringReader("")) } }.parse(InputSource(StringReader(raw)))
    }
    private val offsetTime = Regex("(\\d+(?:\\.\\d+)?|\\.\\d+)(ms|s|m|h)?")
    private val clockTime = Regex("(?:\\d+:){1,2}\\d+(?:\\.\\d+)?")
    private fun time(value: String): Long? {
        val raw = value.trim()
        val offset = offsetTime.matchEntire(raw)
        val millis = if (offset != null) {
            val factor = when (offset.groupValues[2]) {
                "ms" -> 1.0
                "m" -> 60_000.0
                "h" -> 3_600_000.0
                else -> 1000.0
            }
            offset.groupValues[1].toDouble() * factor
        } else if (clockTime.matches(raw)) {
            raw.split(':').fold(0.0) { current, part -> current * 60 + part.toDouble() } * 1000
        } else return null
        return millis.takeIf { it.isFinite() && it in 0.0..86_400_000.0 }?.roundToLong()
    }
    private fun role(element: Element): String = (0 until element.attributes.length).firstNotNullOfOrNull {
        val attribute = element.attributes.item(it)
        attribute.nodeValue.takeIf { attribute.localName == "role" || attribute.nodeName == "role" }
    }.orEmpty()
    private fun excluded(element: Element): Boolean {
        var node: Node? = element
        while (node is Element) {
            val role = role(node)
            if (role.contains("translation", ignoreCase = true) || role.contains("roman", ignoreCase = true)) return true
            node = node.parentNode
        }
        return false
    }
    private fun ttml(raw: String, source: String): Lyrics {
        val nodes = document(raw).getElementsByTagNameNS("*", "p")
        require(nodes.length <= 5000)
        val lines = (0 until nodes.length).mapNotNull { index ->
            val paragraph = nodes.item(index) as Element
            if (excluded(paragraph)) return@mapNotNull null
            val begin = time(paragraph.getAttribute("begin")) ?: return@mapNotNull null
            val end = time(paragraph.getAttribute("end")) ?: time(paragraph.getAttribute("dur"))?.let { begin + it }
            val paragraphRole = role(paragraph)
            val isBackground = paragraphRole.contains("x-bg", ignoreCase = true) || paragraphRole.contains("bg", ignoreCase = true)
            val agent = paragraph.getAttribute("ttm:agent").ifBlank { paragraph.getAttribute("agent") }
            val voice = if (agent.equals("v2", true) || agent.equals("v2000", true)) "v2" else agent
            val text = StringBuilder()
            val words = mutableListOf<TimedWord>()
            var translation: String? = null; var romanization: String? = null
            fun visit(node: Node) {
                if (node is Element) {
                    val role = role(node)
                    if (role.contains("translation", ignoreCase = true)) { translation = node.textContent.trim(); return }
                    if (role.contains("roman", ignoreCase = true)) { romanization = node.textContent.trim(); return }
                    val start = time(node.getAttribute("begin"))
                    if (start != null && node.localName == "span" && node.getElementsByTagNameNS("*", "span").length == 0) {
                        val content = node.textContent
                        if (content.isNotEmpty()) {
                            words += TimedWord(start, content, time(node.getAttribute("end")) ?: time(node.getAttribute("dur"))?.let { start + it })
                            text.append(content)
                        }
                        return
                    }
                    for (i in 0 until node.childNodes.length) visit(node.childNodes.item(i))
                } else if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
                    if (!node.nodeValue.contains('\n')) text.append(node.nodeValue)
                    else if (node.nodeValue.isNotBlank()) text.append(node.nodeValue.replace(Regex("\\s+"), " "))
                }
            }
            for (i in 0 until paragraph.childNodes.length) visit(paragraph.childNodes.item(i))
            LyricLine(begin, text.toString().trim(), words.sortedBy { it.start }, end, translation, romanization, voice = voice, background = isBackground)
        }
        return Lyrics(source, LrcParser.cleanLines(lines.sortedBy { it.start }, synced = true), true)
    }
    private fun qrc(raw: String, source: String): Lyrics {
        val content = if (raw.contains("LyricContent=")) {
            val nodes = document(raw).getElementsByTagName("Lyric_1")
            (nodes.item(0) as? Element)?.getAttribute("LyricContent") ?: return Lyrics(source, emptyList(), false)
        } else raw
        val row = Regex("^\\[(\\d+),(\\d+)](.*)$")
        val word = Regex("([^()]+)\\((\\d+),(\\d+)\\)")
        val lines = content.lineSequence().mapNotNull { line ->
            val match = row.matchEntire(line.trim()) ?: return@mapNotNull null
            val start = match.groupValues[1].toLong(); val end = start + match.groupValues[2].toLong()
            val body = match.groupValues[3]
            val words = word.findAll(body).map { part ->
                val at = part.groupValues[2].toLong()
                TimedWord(at, part.groupValues[1], at + part.groupValues[3].toLong())
            }.toList()
            LyricLine(start, if (words.isNotEmpty()) words.joinToString("") { it.text } else body, words, end)
        }.toList()
        return Lyrics(source, LrcParser.cleanLines(lines.sortedBy { it.start }, synced = true), true)
    }

    private val krcXorKey = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
    private const val KRC_MAX_DECOMPRESSED_BYTES = 4 * 1024 * 1024

    internal fun decodeKrcBytes(bytes: ByteArray): String? {
        if (bytes.size <= 4) return null
        if (bytes[0] != 'k'.code.toByte() || bytes[1] != 'r'.code.toByte() ||
            bytes[2] != 'c'.code.toByte() || bytes[3] != '1'.code.toByte()
        ) return null
        val decrypted = ByteArray(bytes.size - 4)
        for (i in decrypted.indices) {
            decrypted[i] = ((bytes[i + 4].toInt() and 0xFF) xor krcXorKey[i % krcXorKey.size]).toByte()
        }
        val inflater = Inflater()
        return try {
            inflater.setInput(decrypted)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    if (out.size() + n > KRC_MAX_DECOMPRESSED_BYTES) return null
                    out.write(buf, 0, n)
                }
            }
            out.toString(Charsets.UTF_8.name()).removePrefix("\uFEFF")
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    internal fun krc(raw: String, source: String): Lyrics {
        val translations = extractKrcTranslations(raw)
        val lineRegex = Regex("^\\[(\\d+),(\\d+)](.*)$")
        val wordRegex = Regex("<(\\d+),(\\d+),\\d+>([^<]*)")
        val lines = mutableListOf<LyricLine>()
        var lineIdx = 0
        for (rawLine in raw.removePrefix("\uFEFF").lineSequence()) {
            val trimmed = rawLine.trim()
            val match = lineRegex.matchEntire(trimmed) ?: continue
            val start = match.groupValues[1].toLongOrNull() ?: continue
            val dur = match.groupValues[2].toLongOrNull() ?: 0L
            val end = start + dur
            val body = match.groupValues[3]
            val words = wordRegex.findAll(body).mapNotNull { part ->
                val wordOffset = part.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val wordDur = part.groupValues[2].toLongOrNull() ?: 0L
                val text = part.groupValues[3]
                if (text.isEmpty()) null else TimedWord(start + wordOffset, text, start + wordOffset + wordDur)
            }.toList()
            val text = if (words.isNotEmpty()) words.joinToString("") { it.text }.trim()
            else body.replace(Regex("<\\d+,\\d+,\\d+>"), "").trim()
            val translation = translations.getOrNull(lineIdx)?.takeIf { it.isNotBlank() }
            lineIdx++
            if (text.isNotEmpty()) {
                lines += LyricLine(start, text, words, end, translation = translation)
            }
        }
        return Lyrics(source, LrcParser.cleanLines(lines.sortedBy { it.start }, synced = true), true)
    }

    private fun extractKrcTranslations(raw: String): List<String> {
        val match = Regex("\\[language:([A-Za-z0-9+/=_-]+)]").find(raw) ?: return emptyList()
        return runCatching {
            val decoded = Base64.getDecoder().decode(match.groupValues[1]).toString(Charsets.UTF_8)
            val root = Json.parseToJsonElement(decoded).jsonObject
            val contents = root["content"] as? JsonArray ?: return emptyList()
            val transBlock = contents.firstOrNull { el ->
                (el as? JsonObject)?.get("type")?.jsonPrimitive?.intOrNull == 1
            } as? JsonObject ?: return emptyList()
            val rows = transBlock["lyricContent"] as? JsonArray ?: return emptyList()
            rows.map { row ->
                when (row) {
                    is JsonArray -> row.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("").trim()
                    is JsonPrimitive -> row.contentOrNull.orEmpty().trim()
                    else -> ""
                }
            }
        }.getOrDefault(emptyList())
    }
}
