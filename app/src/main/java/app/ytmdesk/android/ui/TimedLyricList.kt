package app.ytmdesk.android.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.ytmdesk.android.lyrics.LrcParser
import app.ytmdesk.android.lyrics.Lyrics
import app.ytmdesk.android.lyrics.TimedWord
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToLong

internal data class LyricClock(
    val position: Long, val sampledAt: Long, val duration: Long,
    val rate: Double, val playing: Boolean, val remote: Boolean, val offset: Int = 0,
) {
    fun at(now: Long): Long {
        if (!playing || sampledAt == 0L) return position + offset
        val horizon = if (remote) 5500L else 700L
        val elapsed = (now - sampledAt).coerceIn(0, horizon)
        return (position + (elapsed * rate).roundToLong()).coerceAtMost(duration.takeIf { it > 0 } ?: Long.MAX_VALUE) + offset
    }
}

@Composable
internal fun TimedLyricList(
    lyrics: Lyrics?, trackId: String?, sample: LyricClock, readings: Map<Int, String>,
    showRoman: Boolean, showTranslation: Boolean, follow: Boolean, onManualScroll: () -> Unit,
    theme: DeskTheme, sizePercent: Int, animateSweep: Boolean, tapToSeek: Boolean,
    onSeek: (Long) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false, centerActive: Boolean = false,
) {
    val lines = lyrics?.lines.orEmpty()
    val synced = lyrics?.synced == true
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val latest by rememberUpdatedState(sample)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clock = remember(trackId) { mutableLongStateOf(sample.position + sample.offset) }
    val duration by rememberUpdatedState(sample.duration)
    val sweepWindows = remember(lines, animateSweep, showRoman, showTranslation, sample.duration) {
        if (!animateSweep) emptyList() else lines.mapIndexed { i, line ->
            val end = line.end ?: lines.getOrNull(i + 1)?.start ?: sample.duration.coerceAtLeast(line.start + 5000)
            val groups = listOf(line.words,
                if (showRoman && !line.romanization.isNullOrBlank()) line.romanizationWords else emptyList(),
                if (showTranslation && !line.translation.isNullOrBlank()) line.translationWords else emptyList())
            groups.flatMap { words -> words.mapIndexed { n, word ->
                word.start until (word.end ?: words.getOrNull(n + 1)?.start ?: end)
            } }
        }
    }
    val windows by rememberUpdatedState(sweepWindows)
    val index by remember(lyrics, clock) { derivedStateOf { if (synced) LrcParser.activeIndex(lines, clock.longValue) else -1 } }
    LaunchedEffect(trackId, lyrics?.source, synced, sample.playing, lifecycle) {
        clock.longValue = latest.at(SystemClock.elapsedRealtime())
        if (synced && sample.playing) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                clock.longValue = latest.at(now)
                if (now - latest.sampledAt < (if (latest.remote) 5500L else 700L) &&
                    windows.getOrNull(index)?.any { clock.longValue in it } == true) {
                    withFrameNanos { }
                } else delay(100)
            }
        }
    }
    LaunchedEffect(sample.position, sample.sampledAt, sample.playing, sample.offset) {
        clock.longValue = latest.at(SystemClock.elapsedRealtime())
    }
    LaunchedEffect(dragged) { if (dragged) onManualScroll() }
    LaunchedEffect(trackId, lyrics, index, follow, dragged, centerActive) {
        if (dragged || !follow || lyrics == null) return@LaunchedEffect
        if (index < 0) {
            if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) list.scrollToItem(0)
            return@LaunchedEffect
        }
        val height = snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        val beforePad = list.layoutInfo.beforeContentPadding
        val itemH = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size
            ?: (height * (if (compact) 0.24f else 0.18f)).toInt()
        val desiredTop = if (centerActive) {
            ((height - itemH) / 2).coerceAtLeast(0)
        } else {
            (height * (if (compact) .24f else .27f)).toInt()
        }
        val offset = beforePad - desiredTop
        if (kotlin.math.abs(list.firstVisibleItemIndex - index) > 5) list.scrollToItem(index, offset)
        else list.animateScrollToItem(index, offset)
    }

    val colors = MaterialTheme.colorScheme
    val highlight = if (theme.light) colors.primary else androidx.compose.ui.graphics.lerp(colors.primary, Color.White, .22f)
    val scale = sizePercent / 100f
    val baseStyle = MaterialTheme.typography.headlineSmall
    val mainStyle = if (compact) {
        when (theme.look) {
            ThemeLook.Terminal -> baseStyle.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium,
                fontSize = (18 * scale).sp, lineHeight = (24 * scale).sp)
            ThemeLook.Minimal -> baseStyle.copy(fontWeight = FontWeight.Medium, fontSize = (19 * scale).sp, lineHeight = (25 * scale).sp)
            else -> baseStyle.copy(fontWeight = FontWeight.Bold, fontSize = (20 * scale).sp, lineHeight = (26 * scale).sp)
        }
    } else {
        when (theme.look) {
            ThemeLook.Terminal -> baseStyle.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium,
                fontSize = (26 * scale).sp, lineHeight = (35 * scale).sp)
            ThemeLook.Minimal -> baseStyle.copy(fontWeight = FontWeight.Medium, fontSize = (27 * scale).sp, lineHeight = (37 * scale).sp)
            ThemeLook.Spotlight, ThemeLook.Hdr, ThemeLook.Light -> baseStyle.copy(fontWeight = FontWeight.ExtraBold,
                fontSize = (30 * scale).sp, lineHeight = (39 * scale).sp)
            else -> baseStyle.copy(fontWeight = FontWeight.Bold, fontSize = (28 * scale).sp, lineHeight = (37 * scale).sp)
        }
    }
    val inactiveMainStyle = if (compact) {
        mainStyle.copy(
            fontSize = (15.5f * scale).sp,
            lineHeight = (21 * scale).sp,
            fontWeight = FontWeight.Medium,
        )
    } else mainStyle
    val activeStyle = if (theme.look == ThemeLook.Hdr)
        mainStyle.copy(shadow = Shadow(colors.primary.copy(alpha = .64f), blurRadius = 14f)) else mainStyle
    val inactive = if (theme.look == ThemeLook.Spotlight) colors.onSurfaceVariant.copy(alpha = .70f) else colors.onSurfaceVariant
    val romanStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = ((if (compact) 11.5f else 15f) * scale).sp,
        lineHeight = ((if (compact) 15.5f else 22f) * scale).sp,
    )
    val translationStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = ((if (compact) 13f else 17f) * scale).sp,
        lineHeight = ((if (compact) 17.5f else 25f) * scale).sp,
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = if (compact) 10.dp else 14.dp,
                end = if (compact) 10.dp else 14.dp,
                top = if (centerActive) maxHeight * .36f else if (compact) 6.dp else 12.dp,
                bottom = if (synced) maxHeight * (if (centerActive) .46f else if (compact) .46f else .55f) else 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp),
        ) {
            itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                val active = i == index
                val nextStart = lines.getOrNull(i + 1)?.start
                val end = line.end ?: nextStart ?: duration.coerceAtLeast(line.start + 5000)
                val shape = RoundedCornerShape(if (theme.look == ThemeLook.Terminal) 6.dp else if (compact) 14.dp else 18.dp)
                val activePlate = when (theme.look) {
                    ThemeLook.Minimal -> Modifier
                    ThemeLook.Spotlight -> Modifier.background(colors.surface.copy(alpha = .68f))
                    ThemeLook.Terminal -> Modifier.background(colors.surface).border(1.dp, colors.primary.copy(alpha = .55f), shape)
                    else -> Modifier.background(Brush.horizontalGradient(listOf(
                        colors.primaryContainer, colors.surface.copy(alpha = if (theme.look == ThemeLook.Glass) .65f else .96f)
                    ))).border(1.dp, colors.outlineVariant, shape)
                }
                val isRightDuet = line.voice.equals("v2", ignoreCase = true)
                val isCenteredRow = centerActive && !isRightDuet
                val alignText = if (isCenteredRow) TextAlign.Center else TextAlign.Unspecified
                val isBg = line.background
                val baseForRow = if (active) activeStyle else inactiveMainStyle
                val effMainStyle = (if (isBg) {
                    baseForRow.copy(
                        fontSize = (baseForRow.fontSize.value * 0.78f).sp,
                        lineHeight = (baseForRow.lineHeight.value * 0.80f).sp,
                        fontWeight = FontWeight.Medium,
                    )
                } else baseForRow).copy(textAlign = alignText)
                val effRomanStyle = romanStyle.copy(textAlign = alignText)
                val effTranslationStyle = translationStyle.copy(textAlign = alignText)
                val lineScale by animateFloatAsState(
                    targetValue = if (!synced || active) (if (compact) 1.015f else 1.028f) else 0.985f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                    label = "lyric_line_scale",
                )
                val lineAlpha by animateFloatAsState(
                    targetValue = if (!synced || active) 1f else if (isBg) 0.56f else 0.72f,
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    label = "lyric_line_alpha",
                )
                Column(Modifier.fillMaxWidth()
                    .graphicsLayer {
                        scaleX = lineScale
                        scaleY = lineScale
                        alpha = lineAlpha
                        transformOrigin = TransformOrigin(when { isRightDuet -> 1f; isCenteredRow -> 0.5f; else -> 0f }, 0.5f)
                    }
                    .clip(shape)
                    .then(if (active) activePlate else Modifier)
                    .semantics { if (active) selected = true }
                    .then(if (synced && tapToSeek) Modifier.clickable { onSeek(line.start.coerceAtLeast(0)) } else Modifier)
                    .padding(
                        horizontal = if (compact) 12.dp else 15.dp,
                        vertical = when {
                            isBg -> if (compact) 4.dp else 6.dp
                            compact -> 7.dp
                            else -> 12.dp
                        },
                    ),
                    horizontalAlignment = when {
                        isRightDuet -> Alignment.End
                        isCenteredRow -> Alignment.CenterHorizontally
                        else -> Alignment.Start
                    },
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp)) {
                    SweepLyric(line.text.ifBlank { "♪" }, effMainStyle, active,
                        if (animateSweep) line.words else emptyList(), end, clock,
                        if (synced) inactive.copy(alpha = if (isBg) 0.55f else inactive.alpha) else colors.onSurface,
                        if (active && theme.look == ThemeLook.Terminal) colors.primary else colors.onSurface.copy(alpha = if (isBg) 0.78f else 1f), highlight)
                    val isInterlude = LrcParser.isInterlude(line.text)
                    if (showRoman && !isInterlude) (line.romanization?.takeIf(String::isNotBlank) ?: readings[i])?.let {
                        SweepLyric(it, effRomanStyle, active, if (animateSweep && !line.romanization.isNullOrBlank()) line.romanizationWords else emptyList(), end, clock,
                            colors.onSurfaceVariant.copy(alpha = .82f), colors.secondary, highlight)
                    }
                    if (showTranslation && !isInterlude) line.translation?.takeIf(String::isNotBlank)?.let {
                        SweepLyric(it, effTranslationStyle, active, if (animateSweep) line.translationWords else emptyList(), end, clock,
                            colors.onSurfaceVariant, colors.onSurface, highlight)
                    }
                }
            }
        }
    }
}

private data class WordCharSpan(val startChar: Int, val endChar: Int, val startMs: Long, val endMs: Long)

private fun buildWordCharSpans(text: String, words: List<TimedWord>, lineEndMs: Long): List<WordCharSpan> {
    if (text.isEmpty() || words.size < 2) return emptyList()
    val spans = ArrayList<WordCharSpan>(words.size)
    var cursor = 0
    val len = text.length
    words.forEachIndexed { idx, w ->
        val rawEnd = w.end ?: words.getOrNull(idx + 1)?.start ?: lineEndMs
        val until = rawEnd.coerceAtLeast(w.start + 120L)
        val token = w.text
        var s = -1
        var e = -1
        if (token.isNotEmpty() && cursor < len) {
            val hit = text.indexOf(token, cursor)
            if (hit >= 0) {
                s = hit
                e = (hit + token.length).coerceAtMost(len)
                cursor = e
            } else {
                val trimmed = token.trim()
                if (trimmed.isNotEmpty()) {
                    val tHit = text.indexOf(trimmed, cursor)
                    if (tHit >= 0) {
                        s = tHit
                        e = (tHit + trimmed.length).coerceAtMost(len)
                        cursor = e
                    }
                }
            }
        }
        if (s < 0 || e <= s) {
            s = (idx * len) / words.size
            e = (((idx + 1) * len) / words.size).coerceIn(s + 1, len)
        }
        spans += WordCharSpan(s, e, w.start, until)
    }
    return spans
}

@Composable
private fun SweepLyric(text: String, style: TextStyle, active: Boolean, words: List<TimedWord>, end: Long,
    clock: LongState, muted: Color, bright: Color, highlight: Color) {
    // Only apply left-to-right word/syllable sweep when true word timings exist (>= 2 tokens);
    // plain and line-synced lyrics simply wrap cleanly across lines.
    val swept = active && words.size >= 2
    if (!swept) {
        Text(text, style = style, color = if (active) bright else muted)
        return
    }
    val wordSpans = remember(text, words, end) { buildWordCharSpans(text, words, end) }
    var layout by remember(text, style) { mutableStateOf<TextLayoutResult?>(null) }
    Box {
        Text(text, style = style, color = bright.copy(alpha = 0.45f))
        Text(text, style = style, color = highlight,
            onTextLayout = { layout = it },
            modifier = Modifier.clearAndSetSemantics {}.drawWithContent {
                val measured = layout ?: return@drawWithContent
                if (wordSpans.isEmpty()) {
                    drawContent()
                    return@drawWithContent
                }
                val pos = clock.longValue
                for (lineIdx in 0 until measured.lineCount) {
                    val lineStart = measured.getLineStart(lineIdx)
                    val lineEnd = measured.getLineEnd(lineIdx, visibleEnd = true)
                    if (lineEnd <= lineStart) continue
                    val top = measured.getLineTop(lineIdx)
                    val bottom = measured.getLineBottom(lineIdx)
                    for (span in wordSpans) {
                        val segS = maxOf(span.startChar, lineStart)
                        val segE = minOf(span.endChar, lineEnd)
                        if (segE <= segS) continue
                        val prog = ((pos - span.startMs).toFloat() / (span.endMs - span.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                        if (prog <= 0f) continue
                        val segLen = (span.endChar - span.startChar).coerceAtLeast(1)
                        val localStartFrac = (segS - span.startChar).toFloat() / segLen
                        val localEndFrac = (segE - span.startChar).toFloat() / segLen
                        val localProg = if (prog >= localEndFrac) 1f
                        else if (prog <= localStartFrac) 0f
                        else ((prog - localStartFrac) / (localEndFrac - localStartFrac).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
                        if (localProg <= 0f) continue
                        val left = measured.getBoundingBox(segS).left
                        val right = measured.getBoundingBox((segE - 1).coerceAtLeast(segS)).right
                        val fillRight = left + (right - left) * localProg
                        if (fillRight > left) {
                            clipRect(left, top, fillRight, bottom) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                }
            })
    }
}
