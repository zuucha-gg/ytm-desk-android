package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text
import android.content.Intent
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.Text as RawText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.lyrics.LyricLine
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShareLyricsDialog(
    track: Track,
    lines: List<LyricLine>,
    initialIndex: Int,
    theme: DeskTheme,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val selectedIndices = remember(track.id) {
        mutableStateListOf<Int>().apply {
            val start = initialIndex.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
            if (lines.isNotEmpty()) {
                add(start)
                if (start + 1 < lines.size) add(start + 1)
            }
        }
    }
    var cardStyle by remember { mutableStateOf("theme") }
    var busy by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(.94f).fillMaxHeight(.88f),
            shape = RoundedCornerShape(24.dp),
            color = colors.surface,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(LocalDeskStrings.current("生成歌词分享海报"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("选择 1–6 行歌词并生成高清图片分享（已选 ${selectedIndices.size} 行）。", fontSize = 12.sp, color = colors.onSurfaceVariant)

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("theme" to "主题配色", "dark" to "黑胶深色", "light" to "质感米白").forEach { (id, label) ->
                        FilterChip(selected = cardStyle == id, onClick = { cardStyle = id }, label = { Text(label) })
                    }
                }

                // Live Preview
                val previewBg = when (cardStyle) {
                    "light" -> Brush.linearGradient(listOf(Color(0xFFF6F4EE), Color(0xFFE8E4DA)))
                    "dark" -> Brush.linearGradient(listOf(Color(0xFF141418), Color(0xFF0A0A0D)))
                    else -> Brush.linearGradient(listOf(theme.panel, theme.background))
                }
                val previewInk = if (cardStyle == "light") Color(0xFF1D1D1F) else Color.White
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(previewBg)
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it) }
                        if (chosen.isEmpty()) {
                            Text(LocalDeskStrings.current("请在下方勾选至少一行歌词"), color = previewInk.copy(alpha = .6f), fontSize = 14.sp)
                        } else {
                            chosen.forEach { line ->
                                RawText(line.text.ifBlank { "♪" }, color = previewInk, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp)
                                line.translation?.takeIf { it.isNotBlank() }?.let { tr ->
                                    RawText(tr, color = previewInk.copy(alpha = .72f), fontSize = 13.sp)
                                }
                            }
                        }
                        HorizontalDivider(color = previewInk.copy(alpha = .15f))
                        RawText("${track.title} — ${track.artist}", color = previewInk.copy(alpha = .85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(lines, key = { idx, _ -> idx }) { idx, line ->
                        if (line.text.isBlank()) return@itemsIndexed
                        val checked = idx in selectedIndices
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (checked) colors.primaryContainer else Color.Transparent)
                                .clickable {
                                    if (checked) selectedIndices.remove(idx)
                                    else if (selectedIndices.size < 6) selectedIndices.add(idx)
                                    else android.widget.Toast.makeText(context, strings("最多选择 6 行歌词"), android.widget.Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                RawText(line.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                line.translation?.takeIf { it.isNotBlank() }?.let {
                                    RawText(it, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(LocalDeskStrings.current("取消")) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !busy && selectedIndices.isNotEmpty(),
                        onClick = {
                            busy = true
                            scope.launch {
                                val chosen = selectedIndices.sorted().mapNotNull { lines.getOrNull(it) }
                                val file = renderLyricCardPng(context, track, chosen, cardStyle, theme)
                                busy = false
                                if (file != null) {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, strings("分享歌词海报")))
                                    onDismiss()
                                } else {
                                    android.widget.Toast.makeText(context, strings("生成图片失败"), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) { Text(if (busy) "正在生成…" else "生成并分享") }
                }
            }
        }
    }
}

private suspend fun renderLyricCardPng(
    context: android.content.Context,
    track: Track,
    lines: List<LyricLine>,
    cardStyle: String,
    theme: DeskTheme,
): File? = withContext(Dispatchers.IO) {
    runCatching {
        val coverBmp = if (track.artwork.isNotBlank()) {
            runCatching {
                val res = ImageLoader(context).execute(
                    ImageRequest.Builder(context).data(track.artwork).size(300).allowHardware(false).build()
                ) as? SuccessResult
                res?.image?.toBitmap()
            }.getOrNull()
        } else null

        val width = 1080
        val pad = 84
        val contentWidth = width - pad * 2
        val textColor = if (cardStyle == "light") android.graphics.Color.parseColor("#1D1D1F") else android.graphics.Color.WHITE
        val subColor = if (cardStyle == "light") android.graphics.Color.parseColor("#666670") else android.graphics.Color.argb(185, 255, 255, 255)
        val topHex = when (cardStyle) {
            "light" -> android.graphics.Color.parseColor("#F6F4EE")
            "dark" -> android.graphics.Color.parseColor("#191A20")
            else -> theme.panel.toArgbInt()
        }
        val botHex = when (cardStyle) {
            "light" -> android.graphics.Color.parseColor("#E6E1D6")
            "dark" -> android.graphics.Color.parseColor("#0A0A0E")
            else -> theme.background.toArgbInt()
        }

        val mainPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val transPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subColor
            textSize = 36f
        }
        val layouts = lines.map { line ->
            val l1 = StaticLayout.Builder.obtain(line.text, 0, line.text.length, mainPaint, contentWidth)
                .setLineSpacing(10f, 1f).build()
            val l2 = line.translation?.takeIf { it.isNotBlank() }?.let { tr ->
                StaticLayout.Builder.obtain(tr, 0, tr.length, transPaint, contentWidth)
                    .setLineSpacing(6f, 1f).build()
            }
            l1 to l2
        }

        val lyricsHeight = layouts.sumOf { (l1, l2) -> l1.height + (l2?.height?.plus(12) ?: 0) + 34 }
        val headerHeight = 200
        val footerHeight = 140
        val totalHeight = (pad + headerHeight + lyricsHeight + footerHeight + pad).coerceAtLeast(920)

        val bmp = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, width.toFloat(), totalHeight.toFloat(), topHex, botHex, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), totalHeight.toFloat(), bgPaint)

        // Header: Artwork + Track metadata
        var curY = pad.toFloat()
        val artSize = 136f
        if (coverBmp != null) {
            val dst = RectF(pad.toFloat(), curY, pad + artSize, curY + artSize)
            val clipPath = Path().apply { addRoundRect(dst, 24f, 24f, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(coverBmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
        }
        val titleX = if (coverBmp != null) pad + artSize + 32f else pad.toFloat()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subColor
            textSize = 30f
        }
        canvas.drawText(track.title.take(32), titleX, curY + 56f, titlePaint)
        canvas.drawText(track.artist.take(40), titleX, curY + 104f, artistPaint)

        curY += headerHeight
        layouts.forEach { (l1, l2) ->
            canvas.save()
            canvas.translate(pad.toFloat(), curY)
            l1.draw(canvas)
            canvas.restore()
            curY += l1.height + 12f
            if (l2 != null) {
                canvas.save()
                canvas.translate(pad.toFloat(), curY)
                l2.draw(canvas)
                canvas.restore()
                curY += l2.height + 22f
            } else {
                curY += 16f
            }
        }

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(45, android.graphics.Color.red(textColor), android.graphics.Color.green(textColor), android.graphics.Color.blue(textColor))
            strokeWidth = 2f
        }
        val footY = totalHeight - pad - 44f
        canvas.drawLine(pad.toFloat(), footY - 36f, (width - pad).toFloat(), footY - 36f, dividerPaint)
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subColor
            textSize = 28f
        }
        val shareFooter = "YTM Desk Next · ${DeskStrings.load(context, DeskLanguage.load(context))("歌词卡片")}"
        canvas.drawText(shareFooter, pad.toFloat(), footY, badgePaint)

        val outFile = File(context.cacheDir, "share-lyrics-${System.currentTimeMillis()}.png")
        outFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bmp.recycle()
        outFile
    }.getOrNull()
}

private fun Color.toArgbInt(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(),
    (red * 255).toInt(),
    (green * 255).toInt(),
    (blue * 255).toInt(),
)
