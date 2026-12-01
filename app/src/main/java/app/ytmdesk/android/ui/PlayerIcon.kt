package app.ytmdesk.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class Glyph(val path: String, val filled: Boolean = false) {
    Play("M8 5.2 Q7 4.7 7 6 V18 Q7 19.3 8 18.8 L19 12.9 Q20.4 12 19 11.1 Z", true),
    Pause("M8.5 5.5 V18.5 M15.5 5.5 V18.5"),
    Previous("M5 5.5 V18.5 M18.5 6 L8.5 12 L18.5 18 Z"),
    Next("M19 5.5 V18.5 M5.5 6 L15.5 12 L5.5 18 Z"),
    Shuffle("M3.5 6.5 H6 C9 6.5 11 17.5 15 17.5 H20 M17 14.5 L20 17.5 L17 20.5 M3.5 17.5 H6 Q8 17.5 9.5 14 M14 7.5 Q15 6.5 16 6.5 H20 M17 3.5 L20 6.5 L17 9.5"),
    Repeat("M19.5 8 H6 A3 3 0 0 0 3 11 V13 M16.5 5 L19.5 8 L16.5 11 M4.5 16 H18 A3 3 0 0 0 21 13 V11 M7.5 13 L4.5 16 L7.5 19"),
    RepeatOne("M19.5 7 H6 A3 3 0 0 0 3 10 V12 M16.5 4 L19.5 7 L16.5 10 M4.5 17 H18 A3 3 0 0 0 21 14 V12 M7.5 14 L4.5 17 L7.5 20 M11 11.5 L12.5 10.5 V14.5"),
    Back("M10 5 L3 12 L10 19 M3 12 H21"),
    Close("M6 6 L18 18 M18 6 L6 18"),
    Down("M5 9 L12 16 L19 9"),
    Lyrics("M20.5 5 H5 A2 2 0 0 0 3 7 V16 A2 2 0 0 0 5 18 H7 L7 21 L11 18 H19 A2 2 0 0 0 21 16 V7 Q21 5 19 5 M7 9 H17 M7 13 H14"),
    Cover("M5.5 3.5 H18.5 A2 2 0 0 1 20.5 5.5 V18.5 A2 2 0 0 1 18.5 20.5 H5.5 A2 2 0 0 1 3.5 18.5 V5.5 A2 2 0 0 1 5.5 3.5 Z M3.5 16 L9 11.5 L13 16 L16 13.5 L20.5 17.5 M15.5 8.5 H15.55"),
    Volume("M3.5 9 H7 L12 5 V19 L7 15 H3.5 Z M15 9 Q18 12 15 15 M17.5 6 Q23 12 17.5 18"),
    Home("M3 10.5 L12 3 L21 10.5 M5.5 9 V20 H9.5 V14 H14.5 V20 H18.5 V9"),
    Search("M16.5 10 A6.5 6.5 0 1 1 3.5 10 A6.5 6.5 0 1 1 16.5 10 M15 15 L21 21"),
    Mic("M12 3 A3 3 0 0 1 15 6 V11 A3 3 0 0 1 9 11 V6 A3 3 0 0 1 12 3 Z M5 11 A7 7 0 0 0 19 11 M12 18 V21 M9 21 H15"),
    History("M3 5 V10 H8 M3.5 10 A8.5 8.5 0 1 1 5.5 18 M12 7.5 V12 L15.5 14"),
    Library("M5 4 V20 M10 4 V20 M15 5 L20 19"),
    Queue("M4 5.5 H20 M4 11 H20 M4 16.5 H11 M16 15 L20.5 18 L16 21 Z"),
    Device("M4 4.5 H20 A1 1 0 0 1 21 5.5 V15.5 A1 1 0 0 1 20 16.5 H4 A1 1 0 0 1 3 15.5 V5.5 A1 1 0 0 1 4 4.5 Z M12 16.5 V20 M8 20 H16"),
    Download("M12 3.5 V15 M7.5 10.5 L12 15 L16.5 10.5 M4 16 V19 A1 1 0 0 0 5 20 H19 A1 1 0 0 0 20 19 V16"),
    Settings("M4 6 H20 M4 12 H20 M4 18 H20 M8 3.5 V8.5 M16 9.5 V14.5 M9 15.5 V20.5"),
    More("M5.5 12 H5.55 M12 12 H12.05 M18.5 12 H18.55"),
    Check("M5 12 L10 17 L19 7"),
    Source("M4 7 H19 M16 4 L19 7 L16 10 M20 17 H5 M8 14 L5 17 L8 20"),
    Follow("M4 9 V6 A2 2 0 0 1 6 4 H9 M15 4 H18 A2 2 0 0 1 20 6 V9 M20 15 V18 A2 2 0 0 1 18 20 H15 M9 20 H6 A2 2 0 0 1 4 18 V15 M9.5 12 H14.5 M12 9.5 V14.5"),
    Group("M9 11 A3 3 0 1 1 9 5 A3 3 0 1 1 9 11 M16 11 A2.5 2.5 0 1 1 16 6 M3.5 19 A5.5 5 0 0 1 14.5 19 M15.5 15 A4 4 0 0 1 20.5 19"),
    Phone("M7 2.5 H17 A1.5 1.5 0 0 1 18.5 4 V20 A1.5 1.5 0 0 1 17 21.5 H7 A1.5 1.5 0 0 1 5.5 20 V4 A1.5 1.5 0 0 1 7 2.5 M11 18.5 H13"),
}

@Composable
internal fun PlayerIcon(glyph: Glyph, label: String?, color: Color, size: Int = 24) {
    val description = label?.let(LocalDeskStrings.current::invoke)
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    val style = remember(glyph) {
        if (glyph.filled) Fill else Stroke(
            width = when (glyph) { Glyph.Pause -> 2.7f; Glyph.More -> 3f; else -> 1.8f },
            cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    Canvas(Modifier.size(size.dp).then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })) {
        scale(this.size.width / 24f, this.size.height / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color, style = style)
        }
    }
}

@Composable
internal fun PlayerButton(glyph: Glyph, label: String, color: Color, enabled: Boolean = true,
    active: Boolean = false, onClick: () -> Unit) {
    val description = LocalDeskStrings.current(label)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = description }) {
        Box(Modifier.size(40.dp).background(
            if (active && enabled) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            PlayerIcon(glyph, null, color.copy(alpha = if (enabled) 1f else .35f), 21)
        }
    }
}
