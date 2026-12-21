package app.ytmdesk.android.ui

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text as RawText
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ytmdesk.android.DeskOptions
import app.ytmdesk.android.DeskViewModel
import app.ytmdesk.android.TrackRow
import app.ytmdesk.android.catalog.CommentsPage
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.playback.AudioQuality
import app.ytmdesk.android.ui.DeskText as Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AudioEffectsDialog(vm: DeskViewModel, remote: Boolean, close: () -> Unit) {
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    var speed by remember(options.playbackSpeed) { mutableFloatStateOf(options.playbackSpeed) }
    var pitch by remember(options.playbackPitch) { mutableFloatStateOf(options.playbackPitch) }
    var reverb by remember(options.reverbPreset) { mutableStateOf(options.reverbPreset) }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(LocalDeskStrings.current("播放速度、音高与空间混响")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (remote) {
                    Text(LocalDeskStrings.current("以下音效将在手机本地播放时即时生效（由 Media3 引擎驱动）。"),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                    )
                }
                Text(LocalDeskStrings.current("快捷音效预设"), fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    data class SoundPreset(val name: String, val spd: Float, val pit: Float, val rev: String)
                    listOf(
                        SoundPreset("原声", 1f, 0f, "off"),
                        SoundPreset("Slowed + Reverb", 0.85f, -2f, "hall"),
                        SoundPreset("Nightcore", 1.25f, 3f, "off"),
                        SoundPreset("K歌 -2 Key", 1f, -2f, "room"),
                        SoundPreset("K歌 +2 Key", 1f, 2f, "room"),
                        SoundPreset("Live 大厅", 1f, 0f, "hall"),
                    ).forEach { p ->
                        val active = kotlin.math.abs(speed - p.spd) < 0.02f && kotlin.math.abs(pitch - p.pit) < 0.5f && reverb == p.rev
                        FilterChip(
                            selected = active,
                            onClick = {
                                speed = p.spd; pitch = p.pit; reverb = p.rev
                                vm.setAudioEffects(p.spd, p.pit, p.rev)
                            },
                            label = { Text(LocalDeskStrings.current(p.name)) },
                        )
                    }
                }
                HorizontalDivider()
                Text("${LocalDeskStrings.current("播放速度")} · ${"%.2f".format(speed)}x", fontWeight = FontWeight.SemiBold)
                DeskSlider(
                    value = speed,
                    onValueChange = { speed = (it * 20f).roundToInt() / 20f },
                    valueRange = 0.25f..2.0f,
                    onValueChangeFinished = { vm.setAudioEffects(speed, pitch, reverb) },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(speed - preset) < 0.02f,
                            onClick = { speed = preset; vm.setAudioEffects(speed, pitch, reverb) },
                            label = { RawText("${preset}x") },
                        )
                    }
                }

                HorizontalDivider()
                val semi = pitch.roundToInt()
                Text("升降调 · ${if (semi > 0) "+$semi" else "$semi"} 半音", fontWeight = FontWeight.SemiBold)
                DeskSlider(
                    value = pitch,
                    onValueChange = { pitch = it.roundToInt().toFloat() },
                    valueRange = -12f..12f,
                    onValueChangeFinished = { vm.setAudioEffects(speed, pitch, reverb) },
                )

                HorizontalDivider()
                Text(LocalDeskStrings.current("空间混响 (Reverb)"), fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("off" to "关闭", "room" to "室内房间", "hall" to "音乐大厅").forEach { (key, label) ->
                        FilterChip(
                            selected = reverb == key,
                            onClick = { reverb = key; vm.setAudioEffects(speed, pitch, key) },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider()
                Text(LocalDeskStrings.current("高级音频增强 (DSP & 衔接)"), fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("卡拉 OK · 人声消除"), fontSize = 14.sp)
                        Text(LocalDeskStrings.current("削弱中置人声并保留低频伴奏。"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(options.vocalRemoval, onCheckedChange = { v -> vm.preferences.update { it.copy(vocalRemoval = v) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("响度均衡 (Loudness Normalization)"), fontSize = 14.sp)
                        Text(LocalDeskStrings.current("自动平衡不同歌曲间的播放响度落差。"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(options.loudnessNormalization, onCheckedChange = { v -> vm.preferences.update { it.copy(loudnessNormalization = v) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("跳过静音片段"), fontSize = 14.sp)
                        Text(LocalDeskStrings.current("自动跳过曲首/曲尾或对话中的无声空白。"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(options.skipSilence, onCheckedChange = { v -> vm.preferences.update { it.copy(skipSilence = v) } })
                }
                Text(
                    if (options.crossfadeSeconds == 0) "交叉淡入淡出切歌 · 关闭"
                    else "交叉淡入淡出切歌 · ${options.crossfadeSeconds} 秒",
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 2, 4, 6, 8, 10, 12).forEach { secs ->
                        FilterChip(
                            selected = options.crossfadeSeconds == secs,
                            onClick = { vm.preferences.update { it.copy(crossfadeSeconds = secs) } },
                            label = { Text(if (secs == 0) "关闭" else "${secs}秒") },
                        )
                    }
                }
                if (options.crossfadeSeconds > 0) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(LocalDeskStrings.current("同专辑连续播放时跳过 Crossfade"), Modifier.weight(1f), fontSize = 13.sp)
                        Switch(options.crossfadeSkipSameAlbum, onCheckedChange = { v -> vm.preferences.update { it.copy(crossfadeSkipSameAlbum = v) } })
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(LocalDeskStrings.current("睡眠定时结束前渐弱淡出"), Modifier.weight(1f), fontSize = 13.sp)
                    Switch(options.sleepFadeOut, onCheckedChange = { v -> vm.preferences.update { it.copy(sleepFadeOut = v) } })
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.resetAudioEffects() }) { Text(LocalDeskStrings.current("恢复默认")) }
        },
        confirmButton = {
            TextButton(onClick = close) { Text(LocalDeskStrings.current("完成")) }
        },
    )
}

@Composable
internal fun AudioQualityDetailDialog(quality: AudioQuality, remote: Boolean, close: () -> Unit) {
    val rows = listOfNotNull(
        "编码格式" to (quality.codec?.takeIf(String::isNotBlank) ?: "未知"),
        quality.container?.takeIf(String::isNotBlank)?.let { "容器封装" to it },
        "标称码率" to (if (quality.bitrate > 0) "${(quality.bitrate + 500) / 1000} kbps" else "未知"),
        quality.averageBitrate.takeIf { it > 0 }?.let { "平均码率" to "${(it + 500) / 1000} kbps" },
        "采样率" to (if (quality.sampleRate > 0) "${quality.sampleRate} Hz" else "未知"),
        "声道" to (if (quality.channels > 0) "${quality.channels} 声道" else "立体声"),
        quality.itag.takeIf { it > 0 }?.let { "流标识 (itag)" to it.toString() },
        quality.contentLength.takeIf { it > 0 }?.let { "文件大小" to "${"%.2f".format(it / (1024.0 * 1024.0))} MB" },
        "传输引擎" to (if (remote) "电脑端联动" else "Android Media3"),
    )
    AlertDialog(
        onDismissRequest = close,
        title = { Text(LocalDeskStrings.current("音轨详细参数")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        RawText(v, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(LocalDeskStrings.current("关闭")) } },
    )
}

@Composable
internal fun TrackCommentsDialog(track: Track, vm: DeskViewModel, close: () -> Unit) {
    var newest by remember(track.id) { mutableStateOf(false) }
    var loading by remember(track.id) { mutableStateOf(false) }
    var error by remember(track.id) { mutableStateOf<String?>(null) }
    var page by remember(track.id) { mutableStateOf<CommentsPage?>(null) }
    var reloadNonce by remember(track.id) { mutableStateOf(0) }

    LaunchedEffect(track.id, newest, reloadNonce) {
        loading = true
        error = null
        try {
            page = vm.loadComments(track.id, newest)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "无法加载留言"
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 580.dp).fillMaxWidth(.94f).heightIn(min = 320.dp, max = 640.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("曲目留言"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        val subtitle = listOfNotNull(
                            track.title,
                            page?.total?.takeIf(String::isNotBlank)?.let { "$it 则留言" },
                        ).joinToString(" · ")
                        RawText(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!newest, onClick = { newest = false }, label = { Text(LocalDeskStrings.current("最相关")) })
                        FilterChip(newest, onClick = { newest = true }, label = { Text(LocalDeskStrings.current("最新")) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { msg ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                        RawText(msg, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        TextButton(onClick = { reloadNonce++ }) { Text(LocalDeskStrings.current("重试")) }
                    }
                }
                val list = page?.comments.orEmpty()
                if (!loading && error == null && list.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(LocalDeskStrings.current("暂无留言内容"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(list, key = { it.id }) { comment ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (comment.avatar.startsWith("https://")) {
                                    AsyncImage(
                                        comment.avatar,
                                        contentDescription = null,
                                        modifier = Modifier.size(32.dp).clip(CircleShape),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Box(
                                        Modifier.size(32.dp).clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        RawText(comment.author.take(1), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RawText(comment.author, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (comment.published.isNotBlank()) {
                                            RawText(comment.published, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                        }
                                    }
                                    RawText(comment.text, fontSize = 13.sp, lineHeight = 18.sp)
                                    if (comment.likes.isNotBlank()) {
                                        RawText("${LocalDeskStrings.current("赞")} ${comment.likes}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text(LocalDeskStrings.current("关闭")) }
                }
            }
        }
    }
}

@Composable
internal fun SimilarTracksDialog(track: Track, vm: DeskViewModel, close: () -> Unit) {
    var loading by remember(track.id) { mutableStateOf(false) }
    var tracks by remember(track.id) { mutableStateOf<List<Track>>(emptyList()) }
    var error by remember(track.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(track.id) {
        loading = true
        error = null
        try {
            tracks = vm.loadRadioTracks(track.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "无法获取相似歌曲"
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 560.dp).fillMaxWidth(.94f).heightIn(min = 280.dp, max = 600.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("相似歌曲推荐"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        RawText(track.title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (tracks.isNotEmpty()) {
                        TextButton(onClick = { vm.play(tracks.first(), tracks); close() }) { Text(LocalDeskStrings.current("播放电台")) }
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                error?.let { RawText(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                if (!loading && error == null && tracks.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(LocalDeskStrings.current("暂无相似歌曲推荐"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(tracks, key = { it.id }) { item ->
                            TrackRow(item, selected = false, enabled = true) {
                                vm.play(item, tracks)
                                close()
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text(LocalDeskStrings.current("关闭")) }
                }
            }
        }
    }
}

@Composable
internal fun DiagnosticLogsDialog(close: () -> Unit) {
    val lines = remember {
        Diagnostics.snapshot().lines().let { all ->
            if (all.size > 160) all.takeLast(160) else all
        }.joinToString("\n")
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 620.dp).fillMaxWidth(.95f).heightIn(min = 320.dp, max = 640.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(LocalDeskStrings.current("近期诊断日志"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    RawText(lines, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text(LocalDeskStrings.current("关闭")) }
                }
            }
        }
    }
}

@Composable
internal fun NeteaseLinkSection(track: Track, vm: DeskViewModel) {
    var input by remember(track.id) { mutableStateOf(vm.getNeteaseLink(track.id)) }
    var status by remember(track.id) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        HorizontalDivider()
        Text(LocalDeskStrings.current("网易云中文译文关联"), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(LocalDeskStrings.current("自动匹配不准确时，粘贴网易云歌曲链接或 ID，保留当前原词时间轴。"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(180) },
            label = { Text(LocalDeskStrings.current("网易云链接或纯数字 ID")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = track.id.matches(Regex("[A-Za-z0-9_-]{11}")),
                onClick = {
                    runCatching { vm.setNeteaseLink(track.id, input) }
                        .onSuccess { saved ->
                            input = saved
                            status = if (saved.isEmpty()) "已取消网易云关联" else "已关联网易云 ID $saved，正在重新匹配译文…"
                        }
                        .onFailure { status = it.message ?: "无效的网易云链接" }
                },
            ) { Text(LocalDeskStrings.current("关联译文")) }
            TextButton(
                enabled = input.isNotBlank(),
                onClick = {
                    runCatching { vm.setNeteaseLink(track.id, "") }
                        .onSuccess { input = ""; status = "已清除关联" }
                },
            ) { Text(LocalDeskStrings.current("清除关联")) }
        }
        if (status.isNotBlank()) RawText(status, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingWindowsSettingsGroup(
    options: DeskOptions,
    update: ((DeskOptions) -> DeskOptions) -> Unit,
    onResetOverlay: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    fun openOverlayPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
        android.widget.Toast.makeText(context, strings("请授予「显示在其他应用上层」权限后再开启悬浮窗"), android.widget.Toast.LENGTH_LONG).show()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val canDraw = Settings.canDrawOverlays(context)
        if (!canDraw) {
            OutlinedButton(onClick = ::openOverlayPermission, modifier = Modifier.fillMaxWidth()) {
                Text(strings("授予「显示在其他应用上层」悬浮窗权限"))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(strings("全透明桌面悬浮歌词"), fontWeight = FontWeight.Medium)
                Text(strings("支持跨应用悬浮与点击穿透，可在桌面上自由拖动"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.overlayEnabled, onCheckedChange = { want ->
                if (want && !Settings.canDrawOverlays(context)) { openOverlayPermission(); return@Switch }
                update { it.copy(overlayEnabled = want) }
            })
        }
        if (options.overlayEnabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(strings(if (options.overlayLocked) "已锁定穿透（取消后可拖动）" else "可拖动位置（点击可锁定）"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.overlayLocked, onCheckedChange = { locked -> update { it.copy(overlayLocked = locked) } })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(strings("应用在前台时自动隐藏悬浮歌词（避免与剧场/播放页重叠）"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.overlayAutoHideInApp, onCheckedChange = { hide -> update { it.copy(overlayAutoHideInApp = hide) } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onResetOverlay) { Text(strings("找回悬浮歌词窗口")) }
            }
            var fontSize by remember(options.overlayFontSize) { mutableFloatStateOf(options.overlayFontSize.toFloat()) }
            Text("${strings("悬浮歌词字号")} · ${fontSize.roundToInt()} sp", fontSize = 13.sp)
            DeskSlider(fontSize, { fontSize = it }, valueRange = 14f..48f,
                onValueChangeFinished = { update { it.copy(overlayFontSize = fontSize.roundToInt()) } })

            var wPct by remember(options.overlayWidthPct) { mutableFloatStateOf(options.overlayWidthPct.toFloat()) }
            Text("${strings("悬浮歌词宽度")} · ${wPct.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(wPct, { wPct = it }, valueRange = 55f..100f,
                onValueChangeFinished = { update { it.copy(overlayWidthPct = wPct.roundToInt()) } })

            var op by remember(options.overlayOpacity) { mutableFloatStateOf(options.overlayOpacity.toFloat()) }
            Text("${strings("文字不透明度")} · ${op.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(op, { op = it }, valueRange = 30f..100f,
                onValueChangeFinished = { update { it.copy(overlayOpacity = op.roundToInt()) } })

            var bgOp by remember(options.overlayBgOpacity) { mutableFloatStateOf(options.overlayBgOpacity.toFloat()) }
            Text("${strings("底板不透明度")} · ${bgOp.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(bgOp, { bgOp = it }, valueRange = 0f..95f,
                onValueChangeFinished = { update { it.copy(overlayBgOpacity = bgOp.roundToInt()) } })

            Text(strings("歌词对齐"), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("left" to "左对齐", "center" to "居中", "right" to "右对齐").forEach { (align, label) ->
                    FilterChip(
                        selected = options.overlayAlign == align,
                        onClick = { update { it.copy(overlayAlign = align) } },
                        label = { Text(strings(label)) },
                    )
                }
            }

            Text(strings("歌词颜色"), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("#FFFFFF" to "纯白", "#1ED760" to "鲜绿", "#7DD3FC" to "天蓝", "#F9A8D4" to "樱粉", "#FDE047" to "暖黄")
                    .forEach { (hex, label) ->
                        FilterChip(
                            selected = options.overlayColorHex.equals(hex, ignoreCase = true),
                            onClick = { update { it.copy(overlayColorHex = hex) } },
                            label = { Text(strings(label)) },
                        )
                    }
            }
        }

        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(strings("当前歌曲悬浮窗"), fontWeight = FontWeight.Medium)
                Text(strings("桌面迷你封面、歌名与进度条悬浮卡片"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.nowWidgetEnabled, onCheckedChange = { want ->
                if (want && !Settings.canDrawOverlays(context)) { openOverlayPermission(); return@Switch }
                update { it.copy(nowWidgetEnabled = want) }
            })
        }
        if (options.nowWidgetEnabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(strings("锁定小窗穿透"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.nowWidgetLocked, onCheckedChange = { locked -> update { it.copy(nowWidgetLocked = locked) } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    update { it.copy(nowWidgetLocked = false, nowWidgetX = 24, nowWidgetY = 260, nowWidgetWidthDp = 270) }
                }) { Text(strings("找回/重置当前歌曲悬浮窗")) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(strings("悬浮窗显示专辑封面"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.nowWidgetShowCover, onCheckedChange = { c -> update { it.copy(nowWidgetShowCover = c) } })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(strings("悬浮窗显示进度条"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.nowWidgetShowProgress, onCheckedChange = { p -> update { it.copy(nowWidgetShowProgress = p) } })
            }
            var w by remember(options.nowWidgetWidthDp) { mutableFloatStateOf(options.nowWidgetWidthDp.toFloat()) }
            Text("${strings("悬浮窗宽度")} · ${w.roundToInt()} dp", fontSize = 13.sp)
            DeskSlider(w, { w = it }, valueRange = 210f..420f,
                onValueChangeFinished = { update { it.copy(nowWidgetWidthDp = w.roundToInt()) } })
            var wf by remember(options.nowWidgetFontScale) { mutableFloatStateOf(options.nowWidgetFontScale.toFloat()) }
            Text("${strings("文字大小")} · ${wf.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(wf, { wf = it }, valueRange = 80f..140f,
                onValueChangeFinished = { update { it.copy(nowWidgetFontScale = wf.roundToInt()) } })
            var wOp by remember(options.nowWidgetOpacity) { mutableFloatStateOf(options.nowWidgetOpacity.toFloat()) }
            Text("${strings("整体不透明度")} · ${wOp.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(wOp, { wOp = it }, valueRange = 30f..100f,
                onValueChangeFinished = { update { it.copy(nowWidgetOpacity = wOp.roundToInt()) } })
            var wBg by remember(options.nowWidgetBgOpacity) { mutableFloatStateOf(options.nowWidgetBgOpacity.toFloat()) }
            Text("${strings("卡片底色不透明度")} · ${wBg.roundToInt()}%", fontSize = 13.sp)
            DeskSlider(wBg, { wBg = it }, valueRange = 0f..100f,
                onValueChangeFinished = { update { it.copy(nowWidgetBgOpacity = wBg.roundToInt()) } })
            Text(strings("小窗文字颜色"), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("#FFFFFF" to "纯白", "#1ED760" to "鲜绿", "#7DD3FC" to "天蓝", "#FDE047" to "暖黄").forEach { (hex, label) ->
                    FilterChip(
                        selected = options.nowWidgetColorHex.equals(hex, ignoreCase = true),
                        onClick = { update { it.copy(nowWidgetColorHex = hex) } },
                        label = { Text(strings(label)) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlockedArtistsSettingsGroup(
    blocked: Set<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(LocalDeskStrings.current("在首页推荐、相似歌曲与搜索中隐藏以下艺人："), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(80) },
                label = { Text(LocalDeskStrings.current("输入艺人名称")) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(enabled = draft.isNotBlank(), onClick = {
                onAdd(draft)
                draft = ""
            }) { Text(LocalDeskStrings.current("屏蔽")) }
        }
        if (blocked.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                blocked.sorted().forEach { name ->
                    FilterChip(
                        selected = true,
                        onClick = { onRemove(name) },
                        label = { RawText("$name  ×") },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceOverridesGroup(
    options: DeskOptions,
    update: ((DeskOptions) -> DeskOptions) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(LocalDeskStrings.current("明暗模式"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "跟随主题", "dark" to "强制深色", "light" to "强制浅色").forEach { (mode, label) ->
                FilterChip(
                    selected = options.appearanceMode == mode,
                    onClick = { update { it.copy(appearanceMode = mode) } },
                    label = { Text(label) },
                )
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("跟随专辑封面自动取色"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("未指定固定强调色时，自动从当前封面提取主色调"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.artworkAccent, onCheckedChange = { v -> update { it.copy(artworkAccent = v) } })
        }

        Text(LocalDeskStrings.current("主题强调色覆盖"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                "" to "默认/自动",
                "#1ED760" to "鲜绿",
                "#38BDF8" to "海蓝",
                "#A855F7" to "暮紫",
                "#FB7185" to "蔷薇",
                "#F59E0B" to "琥珀",
                "#6366F1" to "靛蓝",
            ).forEach { (hex, label) ->
                FilterChip(
                    selected = options.accentOverrideHex.equals(hex, ignoreCase = true),
                    onClick = { update { it.copy(accentOverrideHex = hex) } },
                    label = { Text(label) },
                )
            }
        }

        var radius by remember(options.cornerRadiusDp) { mutableFloatStateOf(options.cornerRadiusDp.toFloat()) }
        Text("界面圆角 · ${radius.roundToInt()} dp", fontSize = 13.sp, fontWeight = FontWeight.Medium)
        DeskSlider(radius, { radius = it }, valueRange = 8f..28f,
            onValueChangeFinished = { update { it.copy(cornerRadiusDp = radius.roundToInt()) } })

        Text(LocalDeskStrings.current("播放页封面动态模糊背景"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("theme" to "跟随主题", "on" to "始终开启", "off" to "关闭").forEach { (mode, label) ->
                FilterChip(
                    selected = options.coverBackdropMode == mode,
                    onClick = { update { it.copy(coverBackdropMode = mode) } },
                    label = { Text(label) },
                )
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(LocalDeskStrings.current("播放页顶部显示时钟"), Modifier.weight(1f), fontSize = 13.sp)
            Switch(options.showClock, onCheckedChange = { v -> update { it.copy(showClock = v) } })
        }
        if (options.showClock) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(LocalDeskStrings.current("使用 24 小时制时钟"), Modifier.weight(1f), fontSize = 13.sp)
                Switch(options.clockFormat24h, onCheckedChange = { v -> update { it.copy(clockFormat24h = v) } })
            }
        }

        HorizontalDivider()
        Text(LocalDeskStrings.current("播放页样式"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("classic" to "经典卡片", "expressive" to "M3 灵动卡片", "immersive" to "沉浸大封面").forEach { (style, label) ->
                FilterChip(
                    selected = options.playerStyle == style,
                    onClick = { update { it.copy(playerStyle = style) } },
                    label = { Text(label) },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("M3 波浪形进度条"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("播放页进度条随音乐节奏产生柔和水波动画"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.wavyProgressBar, onCheckedChange = { v -> update { it.copy(wavyProgressBar = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("动态封面呼吸光效"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("播放时专辑封面呈现柔和微缩放与脉冲光晕"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.animatedArtwork, onCheckedChange = { v -> update { it.copy(animatedArtwork = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("氛围灯效（AmbiLight）"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("在首页与播放页全局投射跟随封面的动态光晕"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.ambientGlow, onCheckedChange = { v -> update { it.copy(ambientGlow = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("高性能模式"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("关闭氛围灯、封面模糊与动态呼吸动画，降低 GPU/电量消耗"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.performanceMode, onCheckedChange = { v -> update { it.copy(performanceMode = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("Pure Black 纯黑 OLED"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("深色模式下将背景与卡片表面强制设为纯黑"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.pureBlack, onCheckedChange = { v -> update { it.copy(pureBlack = v) } })
        }
        Text(LocalDeskStrings.current("迷你播放器背景材质"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("default" to "默认", "transparent" to "透明", "blur" to "毛玻璃模糊", "pure-black" to "纯黑").forEach { (style, label) ->
                FilterChip(
                    selected = options.miniPlayerStyle == style,
                    onClick = { update { it.copy(miniPlayerStyle = style) } },
                    label = { Text(label) },
                )
            }
        }
        Text(LocalDeskStrings.current("歌词动画效果"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("none" to "无", "fade" to "淡入", "glow" to "发光", "karaoke" to "卡拉 OK", "apple" to "Apple 风格").forEach { (anim, label) ->
                FilterChip(
                    selected = options.lyricsAnimationStyle == anim,
                    onClick = { update { it.copy(lyricsAnimationStyle = anim) } },
                    label = { Text(label) },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("紧凑底部导航栏"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("缩窄底部导航高度并隐藏次要文字标签"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.slimNavBar, onCheckedChange = { v -> update { it.copy(slimNavBar = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(LocalDeskStrings.current("自动加载内置 MV 视频流"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(LocalDeskStrings.current("播放官方音乐视频或含画面曲目时自动切换为可内嵌 MV"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Switch(options.preferVideo, onCheckedChange = { v -> update { it.copy(preferVideo = v) } })
        }

        HorizontalDivider()
        val fontCtx = LocalContext.current
        val strings = LocalDeskStrings.current
        var pickingHeading by remember { mutableStateOf(false) }
        val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            runCatching {
                val dir = File(fontCtx.filesDir, "fonts").apply { mkdirs() }
                val dest = File(dir, if (pickingHeading) "custom-heading.ttf" else "custom-body.ttf")
                fontCtx.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
                check(dest.exists() && dest.length() > 100L)
                Typeface.createFromFile(dest)
                update {
                    if (pickingHeading) it.copy(customHeadingFontPath = dest.absolutePath)
                    else it.copy(customBodyFontPath = dest.absolutePath)
                }
                android.widget.Toast.makeText(fontCtx, strings("已应用自定义字体"), android.widget.Toast.LENGTH_SHORT).show()
            }.onFailure {
                android.widget.Toast.makeText(fontCtx, strings("字体文件无效或无法读取 (请选 TTF / OTF)"), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Text(LocalDeskStrings.current("预设字体"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DeskPresetFonts.forEach { (id, label) ->
                FilterChip(
                    selected = options.presetFont == id && options.customBodyFontPath.isBlank(),
                    onClick = {
                        update { it.copy(presetFont = id, customBodyFontPath = "", customHeadingFontPath = "") }
                    },
                    label = { Text(label) },
                )
            }
        }
        Text(LocalDeskStrings.current("自定义字体 (TTF / OTF)"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                pickingHeading = false
                fontPicker.launch(arrayOf("*/*"))
            }) {
                Text(if (options.customBodyFontPath.isNotBlank()) "更换正文字体" else "导入正文字体")
            }
            OutlinedButton(onClick = {
                pickingHeading = true
                fontPicker.launch(arrayOf("*/*"))
            }) {
                Text(if (options.customHeadingFontPath.isNotBlank()) "更换标题字体" else "导入标题字体")
            }
            if (options.customBodyFontPath.isNotBlank() || options.customHeadingFontPath.isNotBlank() || options.presetFont != "system") {
                TextButton(onClick = {
                    update { it.copy(presetFont = "system", customBodyFontPath = "", customHeadingFontPath = "") }
                }) { Text(LocalDeskStrings.current("恢复默认字体")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StorageBreakdownGroup(vm: DeskViewModel) {
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf(app.ytmdesk.android.playback.OfflineLibrary.StorageBreakdown(0L, 0L, 0L)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun reloadStats() {
        stats = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.storageBreakdown() }
    }
    LaunchedEffect(Unit) {
        reloadStats()
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${(bytes / 1024.0).let { "%.1f".format(it) }} KB"
        else -> "${(bytes / (1024.0 * 1024.0)).let { "%.2f".format(it) }} MB"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("总计占用：${formatBytes(stats.totalBytes)}", fontWeight = FontWeight.Medium)
        val total = stats.totalBytes.coerceAtLeast(1L).toFloat()
        val audioFrac = (stats.audioBytes / total).coerceIn(0f, 1f)
        val lyricsFrac = (stats.lyricsBytes / total).coerceIn(0f, 1f)
        val imgFrac = (stats.imageCacheBytes / total).coerceIn(0f, 1f)
        Row(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (audioFrac > 0.01f) Box(Modifier.weight(audioFrac).height(8.dp).background(Color(0xFF4EA8DE)))
            if (lyricsFrac > 0.01f) Box(Modifier.weight(lyricsFrac).height(8.dp).background(Color(0xFFB388EB)))
            if (imgFrac > 0.01f) Box(Modifier.weight(imgFrac).height(8.dp).background(Color(0xFF43D9AD)))
            val rest = (1f - audioFrac - lyricsFrac - imgFrac).coerceAtLeast(0.01f)
            if (stats.totalBytes == 0L || rest > 0.02f) Box(Modifier.weight(rest).height(8.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF4EA8DE)))
                Text("离线音频：${formatBytes(stats.audioBytes)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFB388EB)))
                Text("本地与电脑歌词缓存：${formatBytes(stats.lyricsBytes)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF43D9AD)))
                Text("封面与 HTTP 缓存：${formatBytes(stats.imageCacheBytes)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try { reloadStats() } finally { busy = false }
                }
            }) { Text(LocalDeskStrings.current("刷新")) }
            OutlinedButton(enabled = !busy && stats.imageCacheBytes > 0, onClick = {
                scope.launch {
                    busy = true
                    try {
                        val freed = vm.clearImageCache()
                        reloadStats()
                        message = "已清理图片缓存 (${formatBytes(freed)})"
                    } finally { busy = false }
                }
            }) { Text(LocalDeskStrings.current("清封面缓存")) }
            OutlinedButton(enabled = !busy && stats.lyricsBytes > 0, onClick = {
                scope.launch {
                    busy = true
                    try {
                        val n = vm.clearLyricsCache()
                        reloadStats()
                        message = "已清理 $n 条歌词缓存"
                    } finally { busy = false }
                }
            }) { Text(LocalDeskStrings.current("清歌词缓存")) }
            OutlinedButton(enabled = !busy && stats.audioBytes > 0, onClick = {
                scope.launch {
                    busy = true
                    try {
                        val n = vm.clearAudioCache()
                        reloadStats()
                        message = "已清空 $n 首离线音频"
                    } finally { busy = false }
                }
            }) { Text(LocalDeskStrings.current("清离线音频")) }
        }
    }
}

@Composable
internal fun NetworkProxyGroup(
    options: DeskOptions,
    update: ((DeskOptions) -> DeskOptions) -> Unit,
) {
    var draft by remember(options.proxyUrl) { mutableStateOf(options.proxyUrl) }
    var status by remember(options.proxyUrl) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(LocalDeskStrings.current("支持 HTTP / HTTPS / SOCKS5 代理（局域网与手机电脑互联会继续直连）。"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it; status = null },
            label = { Text(LocalDeskStrings.current("代理地址，如 http://127.0.0.1:7890")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        status?.let { Text(it, fontSize = 12.sp, color = if (it.startsWith("格式")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val normalized = app.ytmdesk.android.core.ProxyConfig.validate(draft)
                if (normalized == null) {
                    status = "格式无效，请使用 http://host:port 或 socks5://host:port"
                } else {
                    update { it.copy(proxyUrl = normalized) }
                    draft = normalized
                    status = if (normalized.isEmpty()) "已关闭代理，恢复直连" else "已应用代理：$normalized"
                }
            }) { Text(LocalDeskStrings.current("应用")) }
            if (options.proxyUrl.isNotEmpty() || draft.isNotEmpty()) {
                OutlinedButton(onClick = {
                    draft = ""
                    update { it.copy(proxyUrl = "") }
                    status = "已恢复直连"
                }) { Text(LocalDeskStrings.current("清除")) }
            }
        }
    }
}

@Composable
internal fun DiscordCustomizationGroup(
    options: DeskOptions,
    update: ((DeskOptions) -> DeskOptions) -> Unit,
) {
    var l1 by remember(options.discordLine1) { mutableStateOf(options.discordLine1) }
    var l2 by remember(options.discordLine2) { mutableStateOf(options.discordLine2) }
    var l3 by remember(options.discordLine3) { mutableStateOf(options.discordLine3) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(LocalDeskStrings.current("隐藏当前曲目详情（仅显示正在使用）"), Modifier.weight(1f), fontSize = 13.sp)
            Switch(options.discordHideDetails, onCheckedChange = { v -> update { it.copy(discordHideDetails = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(LocalDeskStrings.current("在 Discord 显示专辑封面"), Modifier.weight(1f), fontSize = 13.sp)
            Switch(options.discordShowCover, enabled = !options.discordHideDetails, onCheckedChange = { v -> update { it.copy(discordShowCover = v) } })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(LocalDeskStrings.current("在 Discord 显示播放进度"), Modifier.weight(1f), fontSize = 13.sp)
            Switch(options.discordShowProgress, enabled = !options.discordHideDetails, onCheckedChange = { v -> update { it.copy(discordShowProgress = v) } })
        }
        if (!options.discordHideDetails) {
            Text(LocalDeskStrings.current("支持占位符：{title}、{artist}、{album}"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(l1, { l1 = it.take(80) }, label = { Text(LocalDeskStrings.current("主行格式 (Line 1)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(l2, { l2 = it.take(80) }, label = { Text(LocalDeskStrings.current("副行格式 (Line 2)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(l3, { l3 = it.take(80) }, label = { Text(LocalDeskStrings.current("封面提示 (Line 3)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = {
                update {
                    it.copy(
                        discordLine1 = l1.ifBlank { "{title}" },
                        discordLine2 = l2.ifBlank { "{artist}" },
                        discordLine3 = l3.ifBlank { "{album}" },
                    )
                }
            }) { Text(LocalDeskStrings.current("保存 Discord 格式")) }
        }
    }
}

@Composable
internal fun DetailedStatsGroup(vm: DeskViewModel) {
    var stats by remember { mutableStateOf<app.ytmdesk.android.catalog.DetailedRecap?>(null) }
    var refreshNonce by remember { mutableStateOf(0) }
    LaunchedEffect(refreshNonce) {
        stats = runCatching { vm.detailedRecap() }.getOrNull()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val data = stats
        if (data == null) {
            Text(LocalDeskStrings.current("正在统计本机听歌记录…"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (data.totalPlays == 0L) {
            Text(LocalDeskStrings.current("暂无统计数据，播放曲目超过 15 秒后会自动累计。"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("本月 ${data.monthPlays} 次", fontWeight = FontWeight.SemiBold)
                Text("今年 ${data.yearPlays} 次", fontWeight = FontWeight.SemiBold)
                Text("总计 ${data.totalPlays} 次 · ${data.uniqueTracks} 首", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
            }
            if (data.topTracks.isNotEmpty()) {
                HorizontalDivider()
                Text("常听曲目 Top ${data.topTracks.size}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                data.topTracks.forEachIndexed { idx, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        RawText(
                            "${idx + 1}. ${row.title}" + (if (row.artist.isNotBlank()) " — ${row.artist}" else ""),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                        Text("  ${row.plays} 次", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (data.topArtists.isNotEmpty()) {
                HorizontalDivider()
                Text(LocalDeskStrings.current("常听艺人"), fontWeight = FontWeight.Medium, fontSize = 13.sp)
                data.topArtists.take(5).forEachIndexed { idx, artist ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        RawText("${idx + 1}. ${artist.artist}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                        Text("  ${artist.plays} 次", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        TextButton(onClick = { refreshNonce++ }) { Text(LocalDeskStrings.current("刷新统计")) }
    }
}
