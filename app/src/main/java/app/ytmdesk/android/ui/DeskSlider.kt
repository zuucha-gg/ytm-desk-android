package app.ytmdesk.android.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/** A thin desktop-style slider with a 44dp touch target, TalkBack adjustment, and optional M3 wavy track. */
@Composable
fun DeskSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    wavy: Boolean = false, activeMoving: Boolean = false,
    onValueChangeFinished: () -> Unit = {}) {
    val change by rememberUpdatedState(onValueChange)
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val finish by rememberUpdatedState(onValueChangeFinished)
    val range = (valueRange.endInclusive - valueRange.start).coerceAtLeast(.0001f)
    val fraction = ((value - valueRange.start) / range).coerceIn(0f, 1f)
    val wavePhase = if (wavy && enabled && activeMoving) {
        rememberInfiniteTransition(label = "wavy_progress").animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
            label = "wave_phase",
        ).value
    } else 0f
    Canvas(modifier.fillMaxWidth().height(44.dp)
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange)
            if (!enabled) disabled()
            setProgress { next -> if (enabled) { change(next.coerceIn(valueRange)); finish(); true } else false }
        }
        .pointerInput(enabled, valueRange) {
            if (enabled) detectTapGestures { point -> change(valueRange.start + (point.x / size.width).coerceIn(0f, 1f) * range); finish() }
        }
        .pointerInput(enabled, valueRange) {
            if (enabled) detectHorizontalDragGestures(onDragEnd = { finish() }, onDragCancel = { finish() }) { pointer, _ ->
                pointer.consume(); change(valueRange.start + (pointer.position.x / size.width).coerceIn(0f, 1f) * range)
            }
        }) {
        val middle = size.height / 2
        val position = Offset(size.width * fraction, middle)
        drawLine(colors.outline, Offset(0f, middle), Offset(size.width, middle), 4.dp.toPx(), StrokeCap.Round)
        if (enabled && fraction > 0f) {
            if (wavy) {
                val endX = position.x
                val amp = 3.2.dp.toPx()
                val wavelength = 24.dp.toPx()
                val step = 3.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, middle + sin(-wavePhase) * amp)
                    var x = step
                    while (x <= endX) {
                        val y = middle + sin((x / wavelength) * (2.0 * Math.PI).toFloat() - wavePhase) * amp
                        lineTo(x, y)
                        x += step
                    }
                    lineTo(endX, middle + sin((endX / wavelength) * (2.0 * Math.PI).toFloat() - wavePhase) * amp)
                }
                drawPath(
                    path = path,
                    brush = Brush.horizontalGradient(listOf(accent, colors.secondary), endX = endX.coerceAtLeast(1f)),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            } else {
                drawLine(
                    Brush.horizontalGradient(listOf(accent, colors.secondary), endX = position.x),
                    Offset(0f, middle), position, 4.dp.toPx(), StrokeCap.Round
                )
            }
        }
        drawCircle(if (enabled) accent else colors.outline, 6.dp.toPx(), position)
        drawCircle(if (enabled) colors.onPrimary else colors.surface, 2.dp.toPx(), position)
    }
}
