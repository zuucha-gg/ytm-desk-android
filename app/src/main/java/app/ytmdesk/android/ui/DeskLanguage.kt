package app.ytmdesk.android.ui

import android.content.Context
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import org.json.JSONObject

internal enum class DeskLanguage(val tag: String, val label: String) {
    Simplified("zh-CN", "简体中文"),
    Traditional("zh-TW", "繁體中文"),
    English("en", "English"),
    Japanese("ja", "日本語"),
    Korean("ko", "한국어"),
    Malay("ms", "Bahasa Melayu");

    fun save(context: Context) {
        preferences(context).edit().putString("language", tag).apply()
    }

    companion object {
        private fun preferences(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        fun load(context: Context): DeskLanguage =
            entries.firstOrNull { it.tag == preferences(context).getString("language", null) } ?: English
    }
}

internal class DeskStrings(private val entries: Map<String, String> = emptyMap()) {
    private val templates = entries.mapNotNull { (source, translated) ->
        if ("%s" !in source) null
        else Regex(source.split("%s").joinToString("(.+?)") { Regex.escape(it) }) to translated.split("%s")
    }

    operator fun invoke(text: String): String {
        entries[text]?.let { return it }
        for ((pattern, translated) in templates) {
            val match = pattern.matchEntire(text) ?: continue
            if (translated.size != match.groupValues.size) continue
            return buildString {
                translated.forEachIndexed { index, part ->
                    if (index > 0) append(match.groupValues[index])
                    append(part)
                }
            }
        }
        return text
    }

    companion object {
        fun load(context: Context, language: DeskLanguage): DeskStrings {
            if (language == DeskLanguage.Simplified) return DeskStrings()
            val data = context.assets.open("locale/${language.tag}.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(data)
            return DeskStrings(json.keys().asSequence().associateWith(json::getString))
        }
    }
}

internal val LocalDeskStrings = staticCompositionLocalOf { DeskStrings() }

@Composable
internal fun DeskText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = LocalTextStyle.current,
) {
    Text(LocalDeskStrings.current(text), modifier, color = color, fontSize = fontSize,
        fontWeight = fontWeight, letterSpacing = letterSpacing, lineHeight = lineHeight,
        overflow = overflow, maxLines = maxLines, style = style)
}
