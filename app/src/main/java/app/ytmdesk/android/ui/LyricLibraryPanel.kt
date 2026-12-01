package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.material3.Text as RawText

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.ytmdesk.android.DeskViewModel
import app.ytmdesk.android.lyrics.LyricLibraryEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun LyricLibraryPanel(vm: DeskViewModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val strings = LocalDeskStrings.current
    var library by remember { mutableStateOf<List<LyricLibraryEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var stopping by remember { mutableStateOf(false) }
    var unmatched by remember { mutableStateOf<List<String>>(emptyList()) }
    var showUnmatched by remember { mutableStateOf(false) }
    val stopImport = remember { AtomicBoolean() }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var exportEntry by remember { mutableStateOf<LyricLibraryEntry?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val entry = exportEntry
        exportEntry = null
        if (entry != null && uri != null) scope.launch {
            try { vm.exportSavedLyric(entry, uri); result = "已导出 LRC。" }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { result = "无法导出该歌词。" }
        }
    }
    var pendingRemoval by remember { mutableStateOf<LyricLibraryEntry?>(null) }
    var editingEntry by remember { mutableStateOf<LyricLibraryEntry?>(null) }
    var editingDraft by remember { mutableStateOf("") }
    suspend fun refresh() { library = vm.lyricLibrary() }
    LaunchedEffect(Unit) {
        try { refresh() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { result = "歌词库读取失败。" }
        finally { busy = false }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isNotEmpty()) scope.launch {
            busy = true
            stopImport.set(false)
            stopping = false
            unmatched = emptyList()
            progress = 0 to files.size
            result = null
            try {
                val stats = vm.importLyricBatch(files, library, stopImport::get) { count, total ->
                    withContext(Dispatchers.Main.immediate) { progress = count to total }
                }
                refresh()
                unmatched = stats.unmatched
                val summary = "导入 ${stats.imported} 个 · 重复 ${stats.duplicates} 个 · 未匹配 ${stats.unmatched.size} 个 · 无法读取 ${stats.invalid} 个 · 保留原有版本 ${stats.protected} 个"
                result = if (stats.stopped) "已停止 · $summary" else summary
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { result = "无法完成导入，已导入的歌词已保存。" }
            finally { progress = null; busy = false }
        }
    }
    val rows = remember(library, search, filter) {
        library.filter { entry ->
            (filter == 0 || (filter == 1 && !entry.desktop) || (filter == 2 && entry.desktop)) &&
                (search.isBlank() || listOf(entry.title, entry.artist, entry.source, entry.id).any { it.contains(search.trim(), ignoreCase = true) })
        }
    }
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayerButton(Glyph.Down, "关闭歌词库", MaterialTheme.colorScheme.onSurface, !busy, onClick = close)
                    Text(LocalDeskStrings.current("歌词库"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (progress != null) TextButton(onClick = { stopImport.set(true); stopping = true }, enabled = !stopping) {
                        Text(if (stopping) "正在停止…" else "停止导入")
                    } else TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text(LocalDeskStrings.current("批量导入")) }
                }
                val currentProgress = progress
                if (currentProgress != null) {
                    val (count, total) = currentProgress
                    LinearProgressIndicator(progress = { count.toFloat() / total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                    Text("已处理 $count / $total 个文件", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                } else if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(search, { search = it }, label = { Text(LocalDeskStrings.current("搜索歌名、歌手或视频 ID")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部", "本机", "电脑缓存").forEachIndexed { index, label ->
                            FilterChip(filter == index, onClick = { filter = index }, label = { Text(label) })
                        }
                    }
                    Text("${rows.size} 条记录 · ${rows.map { it.id }.distinct().size} 首歌",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    result?.let {
                        val message = if (it.startsWith("已停止 · ")) {
                            strings("已停止 · ${strings(it.removePrefix("已停止 · "))}")
                        } else strings(it)
                        RawText(message, color = MaterialTheme.colorScheme.primary)
                    }
                    if (unmatched.isNotEmpty()) TextButton(onClick = { showUnmatched = true }) { Text(LocalDeskStrings.current("查看未匹配文件")) }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (rows.isEmpty() && !busy) item { Text(LocalDeskStrings.current("没有匹配的歌词。")) }
                    items(rows, key = { "${it.desktop}:${it.id}:${it.fileName}" }) { entry ->
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    RawText(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                    if (entry.artist.isNotBlank()) RawText(entry.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val location = when {
                                        entry.bundled -> "内置歌词"
                                        entry.desktop -> "电脑缓存"
                                        else -> "本机"
                                    }
                                    RawText(listOfNotNull(location,
                                        entry.source.takeIf(String::isNotBlank), "已指定".takeIf { entry.pinned },
                                        "${(entry.bytes + 1023) / 1024} KB").joinToString(" · ") { strings(it) },
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            editingDraft = vm.exportLrcText(entry)
                                            editingEntry = entry
                                        } catch (error: CancellationException) { throw error }
                                        catch (_: Exception) { result = "无法读取该歌词进行编辑。" }
                                        finally { busy = false }
                                    }
                                }, enabled = !busy) { Text(LocalDeskStrings.current("编辑")) }
                                TextButton(onClick = {
                                    exportEntry = entry
                                    val name = entry.title.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").take(100).ifBlank { entry.id }
                                    export.launch("$name.lrc")
                                }, enabled = !busy) { Text(LocalDeskStrings.current("导出")) }
                                if (!entry.bundled) TextButton(onClick = { pendingRemoval = entry }, enabled = !busy) { Text(LocalDeskStrings.current("移除")) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showUnmatched) AlertDialog(onDismissRequest = { showUnmatched = false },
        title = { Text("未匹配文件 · ${unmatched.size}") },
        text = { LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(unmatched) { filename -> Text(filename) }
        } },
        confirmButton = { TextButton(onClick = { showUnmatched = false }) { Text(LocalDeskStrings.current("完成")) } })
    editingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { if (!busy) editingEntry = null },
            title = { Text("编辑 LRC · ${entry.title}") },
            text = {
                OutlinedTextField(
                    value = editingDraft,
                    onValueChange = { editingDraft = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 380.dp),
                    label = { Text(LocalDeskStrings.current("支持 [mm:ss.xx] LRC 时间戳或纯文本")) },
                )
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { editingEntry = null }) { Text(LocalDeskStrings.current("取消")) } },
            confirmButton = {
                TextButton(enabled = !busy && editingDraft.isNotBlank(), onClick = {
                    val target = entry
                    val text = editingDraft
                    editingEntry = null
                    scope.launch {
                        busy = true
                        try {
                            vm.saveEditedLyrics(app.ytmdesk.android.catalog.Track(target.id, target.title, target.artist), text)
                            result = "已保存手动编辑的歌词。"
                            refresh()
                        } catch (error: CancellationException) { throw error }
                        catch (e: Exception) { result = e.message ?: "保存编辑失败。" }
                        finally { busy = false }
                    }
                }) { Text(LocalDeskStrings.current("保存并固定")) }
            },
        )
    }
    pendingRemoval?.let { entry ->
        AlertDialog(onDismissRequest = { pendingRemoval = null }, title = { Text(LocalDeskStrings.current("移除这条手机缓存？")) },
            text = { RawText(entry.title) },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(LocalDeskStrings.current("取消")) } },
            confirmButton = { TextButton(onClick = {
                pendingRemoval = null
                scope.launch {
                    busy = true
                    try { result = if (vm.removeSavedLyric(entry)) "已移除手机缓存。" else "该记录已不存在。"; refresh() }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) { result = "移除失败。" }
                    finally { busy = false }
                }
            }) { Text(LocalDeskStrings.current("移除")) } })
    }
}
