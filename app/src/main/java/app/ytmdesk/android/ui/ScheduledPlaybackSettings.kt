package app.ytmdesk.android.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text as RawText
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.playback.ScheduledPlayback
import app.ytmdesk.android.playback.nextPlaybackTime
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduledPlaybackSettings(scheduler: ScheduledPlayback, track: Track?, language: DeskLanguage) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val planned by scheduler.alarm.collectAsStateWithLifecycle()
    val sleep by scheduler.sleepTimer.collectAsStateWithLifecycle()
    var remainingSec by remember { mutableStateOf(0L) }
    LaunchedEffect(sleep) {
        if (sleep.endsAtMs <= 0L) { remainingSec = 0L; return@LaunchedEffect }
        while (true) {
            val rem = ((sleep.endsAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            remainingSec = rem
            if (rem == 0L) break
            delay(1000L)
        }
    }
    var allowed by remember { mutableStateOf(scheduler.canSchedule()) }
    var editing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val formatter = remember(language) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(Locale.forLanguageTag(language.tag))
    }
    DisposableEffect(lifecycle, scheduler) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = scheduler.canSchedule()
                scheduler.clearExpired()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(scheduler) { scheduler.clearExpired() }
    DeskText("睡眠定时器 · 到点渐弱停止", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (sleep.endOfTrack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeskText("将在本首歌曲播完后自动暂停", modifier = Modifier.weight(1f))
            TextButton(onClick = scheduler::cancelSleepTimer) { DeskText("取消") }
        }
    } else if (sleep.endsAtMs > System.currentTimeMillis()) {
        val m = remainingSec / 60
        val s = remainingSec % 60
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeskText("剩余 %02d:%02d 后暂停".format(m, s), modifier = Modifier.weight(1f))
            TextButton(onClick = scheduler::cancelSleepTimer) { DeskText("取消") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(15, 30, 45, 60).forEach { mins ->
            FilterChip(
                selected = false,
                onClick = { scheduler.startSleepTimer(mins) },
                label = { DeskText("$mins 分钟") },
            )
        }
        FilterChip(
            selected = sleep.endOfTrack,
            onClick = {
                if (sleep.endOfTrack) scheduler.cancelSleepTimer() else scheduler.startEndOfTrackSleep()
            },
            label = { DeskText("播完本首") },
        )
    }
    HorizontalDivider()
    val plan = planned
    if (plan != null) {
        DeskText("开始时间 · ${formatter.format(Instant.ofEpochMilli(plan.at).atZone(ZoneId.systemDefault()))}")
        RawText(plan.track.title, style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = {
            error = if (scheduler.cancel()) null else "无法取消定时播放。"
        }) { DeskText("取消定时播放") }
    } else {
        DeskText("到指定时间，在这台手机上从头播放选定的歌曲。")
    }
    if (!allowed) {
        DeskText("请允许「闹钟和提醒」，以便锁屏时也能按时播放。",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:${context.packageName}")))
            } catch (_: ActivityNotFoundException) {
                error = "无法打开闹钟权限设置。"
            }
        }) { DeskText("打开闹钟权限") }
    }
    if (track == null && plan == null) {
        DeskText("先在这台手机上选择一首歌曲。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button(onClick = { editing = true; error = null }, enabled = allowed && track != null) {
        DeskText(if (plan == null) "设置播放时间" else "重新设置播放时间")
    }
    error?.let { DeskText(it, color = MaterialTheme.colorScheme.error) }
    if (editing && track != null) {
        val initial = remember { ZonedDateTime.now().plusMinutes(5) }
        var hour by remember { mutableStateOf(initial.hour.toString()) }
        var minute by remember { mutableStateOf(initial.minute.toString().padStart(2, '0')) }
        val h = hour.toIntOrNull()?.takeIf { it in 0..23 }
        val m = minute.toIntOrNull()?.takeIf { it in 0..59 }
        val next = if (h != null && m != null) nextPlaybackTime(ZonedDateTime.now(), LocalTime.of(h, m)) else null
        AlertDialog(onDismissRequest = { editing = false },
            title = { DeskText("定时播放") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RawText(track.title, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(hour, { hour = it.filter { digit -> digit in '0'..'9' }.take(2) },
                            modifier = Modifier.weight(1f), singleLine = true, label = { DeskText("小时（0–23）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(minute, { minute = it.filter { digit -> digit in '0'..'9' }.take(2) },
                            modifier = Modifier.weight(1f), singleLine = true, label = { DeskText("分钟（0–59）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    next?.let { DeskText("开始时间 · ${formatter.format(it)}", Modifier.fillMaxWidth()) }
                }
            },
            confirmButton = {
                TextButton(enabled = next != null, onClick = {
                    val time = next ?: return@TextButton
                    if (scheduler.schedule(time.toInstant().toEpochMilli(), track)) editing = false
                    else {
                        editing = false
                        allowed = scheduler.canSchedule()
                        error = "无法设置定时播放，请重试。"
                    }
                }) { DeskText("保存定时播放") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { DeskText("取消") } },
        )
    }
}
