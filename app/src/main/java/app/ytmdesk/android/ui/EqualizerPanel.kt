package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ytmdesk.android.playback.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EqualizerPanel(eq: DeskEqualizer, remote: Boolean, close: () -> Unit) {
    val state by eq.state.collectAsStateWithLifecycle()
    val curve = state.curve
    var slotIndex by remember { mutableIntStateOf(0) }
    val slot = state.slots[slotIndex]
    var slotName by remember { mutableStateOf<String?>(null) }
    var autoEqOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val autoEqRepo = remember(context) { AutoEqRepository(context.applicationContext) }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerButton(Glyph.Down, "关闭均衡器", MaterialTheme.colorScheme.onSurface, onClick = close)
                    Column(Modifier.weight(1f)) {
                        Text(LocalDeskStrings.current("均衡器"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(LocalDeskStrings.current("手机播放 · 10 段"), style = MaterialTheme.typography.labelMedium)
                    }
                    Switch(state.enabled, onCheckedChange = eq::enable)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (remote) Text(LocalDeskStrings.current("当前由电脑播放，以下设置会在切回手机播放后生效。"), color = MaterialTheme.colorScheme.primary)
                    EqualizerResponse(curve)
                    Text(LocalDeskStrings.current("预设"), fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EQ_PRESETS.forEach { preset ->
                            FilterChip(selected = preset.bands == curve.bands && preset.preamp == curve.preamp, onClick = { eq.preset(preset) }, label = { Text(LocalDeskStrings.current(preset.name)) })
                        }
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(LocalDeskStrings.current("AutoEQ 耳机频响校准"), fontWeight = FontWeight.Bold)
                            Text(LocalDeskStrings.current("从 AutoEQ 开源数据库搜索你的耳机型号并套用 10 段补偿曲线。"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { autoEqOpen = true }) { Text(LocalDeskStrings.current("选择耳机")) }
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(LocalDeskStrings.current("频段增益"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        TextButton(onClick = eq::reset) { Text(LocalDeskStrings.current("重置曲线")) }
                    }
                    EQ_FREQUENCIES.forEachIndexed { index, hz ->
                        EqualizerSlider(if (hz < 1000) "$hz Hz" else "${hz / 1000} kHz", curve.bands[index], EQ_GAIN_RANGE,
                            format = ::formatDb, onChange = { eq.band(index, it) })
                    }
                    HorizontalDivider()
                    Text(LocalDeskStrings.current("输出"), fontWeight = FontWeight.Bold)
                    EqualizerSlider("前级增益", curve.preamp, EQ_PREAMP_RANGE, ::formatDb, eq::preamp, resetToZero = true)
                    EqualizerSlider("左右平衡", curve.balance, -100..100,
                        { if (it == 0) "居中" else if (it < 0) "左 ${-it}%" else "右 $it%" }, eq::balance, resetToZero = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(LocalDeskStrings.current("自动留出余量"))
                            Text(LocalDeskStrings.current("频段提升时自动降低前级，减少削波。"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(curve.autoHeadroom, onCheckedChange = eq::autoHeadroom)
                    }
                    HorizontalDivider()
                    Text(LocalDeskStrings.current("自定义存档"), fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.slots.forEachIndexed { index, value ->
                            FilterChip(index == slotIndex, onClick = { slotIndex = index }, label = { Text(value?.name ?: "存档 ${index + 1}", maxLines = 1) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { slotName = slot?.name ?: "存档 ${slotIndex + 1}" }) { Text(if (slot == null) "保存" else "覆盖保存") }
                        TextButton(enabled = slot != null, onClick = { eq.loadSlot(slotIndex) }) { Text(LocalDeskStrings.current("载入")) }
                        TextButton(enabled = slot != null, onClick = { eq.clearSlot(slotIndex) }) { Text(LocalDeskStrings.current("清空")) }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
    slotName?.let { name ->
        AlertDialog(onDismissRequest = { slotName = null }, title = { Text(LocalDeskStrings.current("保存均衡器存档")) },
            text = { OutlinedTextField(name, { slotName = it.take(32) }, label = { Text(LocalDeskStrings.current("存档名称")) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { eq.saveSlot(slotIndex, name); slotName = null }) { Text(LocalDeskStrings.current("保存")) } },
            dismissButton = { TextButton(onClick = { slotName = null }) { Text(LocalDeskStrings.current("取消")) } })
    }
    if (autoEqOpen) {
        val strings = LocalDeskStrings.current
        AutoEqPickerDialog(repo = autoEqRepo, onPick = { entry, pickedCurve ->
            eq.applyCurve(pickedCurve)
            autoEqOpen = false
            android.widget.Toast.makeText(context, strings("已套用 AutoEQ：${entry.name}"), android.widget.Toast.LENGTH_SHORT).show()
        }, onClose = { autoEqOpen = false })
    }
}

@Composable
private fun AutoEqPickerDialog(
    repo: AutoEqRepository,
    onPick: (AutoEqIndexEntry, EqualizerCurve) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<AutoEqIndexEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        loading = true
        error = null
        repo.search(query).onSuccess {
            items = it
        }.onFailure {
            error = it.message ?: "无法加载 AutoEQ 索引"
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(LocalDeskStrings.current("AutoEQ 耳机库")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(LocalDeskStrings.current("搜索耳机型号（如 AirPods Pro / HD 600 / Sony XM5）")) },
                )
                if (loading || applying) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    items(items, key = { it.path }) { entry ->
                        Column(
                            Modifier.fillMaxWidth().clickable(enabled = !applying) {
                                applying = true
                                error = null
                                scope.launch {
                                    repo.fetchCurve(entry).onSuccess { curve ->
                                        onPick(entry, curve)
                                    }.onFailure { err ->
                                        error = err.message ?: "加载曲线失败"
                                    }
                                    applying = false
                                }
                            }.padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            androidx.compose.material3.Text(entry.name, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text(
                                listOfNotNull(entry.source, entry.rig).joinToString(" · "),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(LocalDeskStrings.current("关闭")) } },
    )
}

private fun formatDb(value: Int): String = "%+.1f dB".format(value / 100f)

@Composable
private fun EqualizerSlider(label: String, value: Int, range: IntRange, format: (Int) -> String,
    onChange: (Int) -> Unit, resetToZero: Boolean = false) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val current = drag ?: value.toFloat()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.width(66.dp), fontSize = 13.sp)
        DeskSlider(current, { drag = it }, modifier = Modifier.weight(1f), valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { drag?.let { onChange(it.roundToInt()) }; drag = null })
        Text(format(current.roundToInt()), Modifier.width(if (resetToZero) 55.dp else 73.dp), fontSize = 12.sp, maxLines = 1)
        if (resetToZero) TextButton(
            onClick = { drag = null; onChange(0) },
            enabled = current.roundToInt() != 0,
            modifier = Modifier.semantics { contentDescription = "重置$label" },
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) { Text(LocalDeskStrings.current("重置")) }
    }
}

@Composable
private fun EqualizerResponse(curve: EqualizerCurve) {
    val graph = remember(curve) {
        val values = eqResponse(eqFilters(curve, 48_000), 48_000)
        val input = eqInputDb(curve, values.maxOrNull() ?: 0.0)
        values.map { (it + input).toFloat() }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(LocalDeskStrings.current("响度曲线"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val span = maxOf(12f, graph.maxOf { kotlin.math.abs(it) })
            for (fraction in listOf(.125f, .5f, .875f)) {
                drawLine(colors.onSurface.copy(alpha = if (fraction == .5f) .22f else .12f),
                    Offset(0f, size.height * fraction), Offset(size.width, size.height * fraction))
            }
            val path = Path()
            graph.forEachIndexed { index, db ->
                val x = size.width * index / (graph.size - 1)
                val y = size.height * (.5f - db / span * .45f)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, colors.primary, style = Stroke(2.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("20 Hz", "200 Hz", "2 kHz", "20 kHz").forEach { Text(it, fontSize = 10.sp, color = colors.onSurfaceVariant) }
        }
    }
}
