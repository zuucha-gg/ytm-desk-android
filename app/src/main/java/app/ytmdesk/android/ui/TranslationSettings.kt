package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text as RawText
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.ytmdesk.android.lyrics.LyricTranslator
import app.ytmdesk.android.lyrics.translationLanguages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LyricTranslationLanguage(translator: LyricTranslator) {
    val saved by translator.configuration.collectAsState()
    val scope = rememberCoroutineScope()
    var languages by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { languages = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            RawText(saved.target, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(LocalDeskStrings.current("更改"))
        }
        DropdownMenu(expanded = languages, onDismissRequest = { languages = false }) {
            translationLanguages.forEach { value ->
                DropdownMenuItem(text = { RawText(value) }, trailingIcon = {
                    if (value == saved.target) PlayerIcon(Glyph.Check, null, MaterialTheme.colorScheme.primary, 18)
                }, onClick = {
                    languages = false
                    scope.launch {
                        busy = true
                        try { translator.setTarget(value); status = null }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { status = "无法保存设置。" }
                        finally { busy = false }
                    }
                })
            }
        }
    }
    Text(LocalDeskStrings.current("此设置用于自动补译。"), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)
    status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun TranslationSettings(translator: LyricTranslator) {
    val saved by translator.configuration.collectAsState()
    val scope = rememberCoroutineScope()
    var editingLocal by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    Text(LocalDeskStrings.current("自动补译"), style = MaterialTheme.typography.titleMedium)
    Text(LocalDeskStrings.current("网易云 → 本地 AI → 云端 API → Google 翻译"))
    Text(LocalDeskStrings.current("网易云提供中文译文，其他服务只处理缺少译文的歌词行。"),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    for ((local, provider, endpoint) in listOf(
        Triple(true, "本地 AI", saved.local), Triple(false, "云端 API", saved.api),
    )) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(provider, style = MaterialTheme.typography.titleSmall)
                Text(endpoint?.model ?: "未配置", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(enabled = !busy, onClick = { editingLocal = local }) { Text(LocalDeskStrings.current("配置")) }
            if (endpoint != null) TextButton(enabled = !busy, onClick = { scope.launch {
            busy = true
            try { translator.disableEndpoint(local); status = null }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "无法保存设置。" }
            finally { busy = false }
            } }) { Text(LocalDeskStrings.current("关闭")) }
        }
    }
    status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val local = editingLocal
    if (local != null) {
        val endpoint = if (local) saved.local else saved.api
        var url by remember(local) { mutableStateOf(endpoint?.base.orEmpty()) }
        var model by remember(local) { mutableStateOf(endpoint?.model ?: if (local) "qwen2.5:1.5b" else "") }
        var key by remember { mutableStateOf("") }
        var error by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { if (!busy) editingLocal = null },
            title = { Text(if (local) "本地 AI（Ollama）" else "云端 API") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (local) "填写运行 Ollama 的设备在局域网中的地址。" else "云端 API 使用 HTTPS 和 OpenAI 兼容接口。")
                    OutlinedTextField(url, { url = it }, label = { Text("Base URL") },
                        placeholder = { Text(if (local) "http://192.168.1.20:11434/v1" else "https://api.example.com/v1") },
                        singleLine = true)
                    OutlinedTextField(model, { model = it }, label = { Text(LocalDeskStrings.current("模型")) }, singleLine = true)
                    if (!local) OutlinedTextField(key, { key = it }, label = { Text(if (endpoint?.key.isNullOrBlank()) "API Key（可选）" else "API Key（留空保留）") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (error) Text(LocalDeskStrings.current("请检查地址、模型和 API Key。"), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = { scope.launch {
                busy = true
                error = false
                try {
                    translator.saveEndpoint(local, url, model, key.ifBlank {
                        endpoint?.key.orEmpty().takeIf { !local && url.trim() == endpoint?.base }.orEmpty()
                    })
                    editingLocal = null
                    status = null
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = true }
                finally { busy = false }
            } }) { Text(LocalDeskStrings.current("保存")) } },
            dismissButton = { TextButton(enabled = !busy, onClick = { editingLocal = null }) { Text(LocalDeskStrings.current("取消")) } })
    }
}
