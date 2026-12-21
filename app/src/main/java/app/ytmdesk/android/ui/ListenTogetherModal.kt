package app.ytmdesk.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.ytmdesk.android.connect.ListenTogetherState
import app.ytmdesk.android.connect.LtRole

/**
 * 共同收听弹窗：高保真还原「共同收听」双页签卡片（加入房间 / 主持房间）及房间同步管理面板。
 */
@Composable
internal fun ListenTogetherModal(
    state: ListenTogetherState,
    defaultNickname: String,
    canSuggestCurrent: Boolean,
    onCreateRoom: (username: String, customServer: String?) -> Unit,
    onJoinRoom: (inviteCode: String, username: String) -> Unit,
    onLeaveRoom: () -> Unit,
    onApproveJoin: (userId: String) -> Unit,
    onRejectJoin: (userId: String) -> Unit,
    onKickUser: (userId: String) -> Unit,
    onTransferHost: (userId: String) -> Unit,
    onSuggestCurrent: () -> Unit,
    onApproveSuggestion: (suggestionId: String) -> Unit,
    onRejectSuggestion: (suggestionId: String) -> Unit,
    onRequestSync: () -> Unit,
    onSetAutoApprove: (Boolean) -> Unit,
    onSetSyncVolume: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var tab by rememberSaveable { mutableStateOf("join") } // "join" | "host"
    var nickname by rememberSaveable { mutableStateOf(defaultNickname) }
    var inviteInput by rememberSaveable { mutableStateOf("") }
    var customServer by rememberSaveable { mutableStateOf("") }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf("") }

    LaunchedEffect(defaultNickname) {
        if (nickname.isBlank() && defaultNickname.isNotBlank()) {
            nickname = defaultNickname
        }
    }

    val inRoom = state.role != LtRole.NONE
    val busy = state.connecting || state.waitingApproval

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 18.dp, vertical = 24.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerIcon(Glyph.Group, "共同收听", colors.primary, 22)
                    Spacer(Modifier.width(10.dp))
                    Text(LocalDeskStrings.current("共同收听"),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text(LocalDeskStrings.current("关闭")) }
                }

                Text(LocalDeskStrings.current("无论身在何处，都能与好友实时同步享受同一首音乐。"),
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 18.sp,
                )

                if (!inRoom) {
                    // Segmented tab pill bar matching screenshot
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.surfaceContainerLowest)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("join" to "加入房间", "host" to "主持房间").forEach { (key, label) ->
                            val selected = tab == key
                            Surface(
                                modifier = Modifier.weight(1f),
                                onClick = { tab = key; localError = "" },
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) colors.surface else colors.surfaceContainerLowest,
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp,
                                        color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Text(LocalDeskStrings.current("显示名称"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it; localError = "" },
                        placeholder = { Text(LocalDeskStrings.current("请输入您的昵称")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )

                    if (tab == "join") {
                        Text(LocalDeskStrings.current("邀请码"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                        OutlinedTextField(
                            value = inviteInput,
                            onValueChange = { inviteInput = it; localError = "" },
                            placeholder = { Text(LocalDeskStrings.current("在此贴上朋友传给您的邀请码")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                        )
                        Text(LocalDeskStrings.current("邀请码内已包含所有服务器连线资讯，无需手动设定其他参数。"),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                            lineHeight = 17.sp,
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(LocalDeskStrings.current("自动批准好友加入申请"), modifier = Modifier.weight(1f), fontSize = 14.sp)
                            Switch(checked = state.autoApprove, onCheckedChange = onSetAutoApprove)
                        }
                        TextButton(onClick = { showAdvanced = !showAdvanced }) {
                            Text(if (showAdvanced) "收起自订中继服务器" else "自订中继服务器（可选）", fontSize = 12.sp)
                        }
                        if (showAdvanced) {
                            OutlinedTextField(
                                value = customServer,
                                onValueChange = { customServer = it },
                                label = { Text(LocalDeskStrings.current("WebSocket 服务器（留空使用预设中继）")) },
                                placeholder = { Text("wss://metroserverx.meowery.eu/ws") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                            )
                        }
                        Text(LocalDeskStrings.current("创建房间后将自动生成包含连线资讯的邀请码，复制即可分享给好友。"),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }

                    val errText = localError.ifBlank { state.error }
                    if (errText.isNotBlank()) {
                        Text(errText, color = colors.error, fontSize = 12.sp)
                    } else if (busy && state.statusMessage.isNotBlank()) {
                        Text(state.statusMessage, color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            localError = ""
                            val cleanName = nickname.trim()
                            if (cleanName.isEmpty()) {
                                localError = "请输入您的昵称"
                                return@Button
                            }
                            if (tab == "join") {
                                if (inviteInput.trim().isEmpty()) {
                                    localError = "请贴上朋友传给您的邀请码"
                                    return@Button
                                }
                                onJoinRoom(inviteInput, cleanName)
                            } else {
                                onCreateRoom(cleanName, customServer.trim().ifBlank { null })
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            when {
                                tab == "join" && state.waitingApproval -> "等待主持人批准…"
                                busy -> "正在连线…"
                                tab == "join" -> "加入房间"
                                else -> "主持房间"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (busy) {
                        OutlinedButton(
                            onClick = onLeaveRoom,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(999.dp),
                        ) { Text(LocalDeskStrings.current("取消连线")) }
                    }
                } else {
                    // Active room panel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceContainerLowest)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (state.role == LtRole.HOST) "主持中" else "共同收听中",
                                color = colors.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.weight(1f))
                            Text("房号 ${state.roomCode}", color = colors.onSurfaceVariant, fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                state.inviteCode.ifBlank { state.roomCode },
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.width(8.dp))
                            val strings = LocalDeskStrings.current
                            Button(
                                onClick = {
                                    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clip.setPrimaryClip(ClipData.newPlainText("共同收听邀请码", state.inviteCode.ifBlank { state.roomCode }))
                                    Toast.makeText(context, strings("邀请码已复制"), Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) { Text(LocalDeskStrings.current("复制邀请码"), fontSize = 12.sp) }
                        }
                    }

                    state.currentTrack?.takeIf { it.id.isNotBlank() }?.let { t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceContainer)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title.ifBlank { t.id }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${t.artist.ifBlank { "未知歌手" }} · ${if (state.isPlaying) "正在播放" else "已暂停"}",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = onRequestSync) { Text(LocalDeskStrings.current("同步"), fontSize = 12.sp) }
                        }
                    }

                    if (state.role == LtRole.HOST && state.pendingJoins.isNotEmpty()) {
                        Text("待批准加入 (${state.pendingJoins.size})", fontSize = 12.sp, color = colors.onSurfaceVariant)
                        state.pendingJoins.forEach { req ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.surfaceContainer)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(req.username, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                TextButton(onClick = { onApproveJoin(req.userId) }) { Text(LocalDeskStrings.current("批准")) }
                                TextButton(onClick = { onRejectJoin(req.userId) }) { Text(LocalDeskStrings.current("拒绝")) }
                            }
                        }
                    }

                    if (state.role == LtRole.HOST && state.pendingSuggestions.isNotEmpty()) {
                        Text("好友点歌建议 (${state.pendingSuggestions.size})", fontSize = 12.sp, color = colors.onSurfaceVariant)
                        state.pendingSuggestions.forEach { sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.surfaceContainer)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${sug.fromUsername} 推荐：${sug.track.title}",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = { onApproveSuggestion(sug.suggestionId) }) { Text(LocalDeskStrings.current("插播")) }
                                TextButton(onClick = { onRejectSuggestion(sug.suggestionId) }) { Text(LocalDeskStrings.current("忽略")) }
                            }
                        }
                    }

                    Text("房间成员 (${state.users.size})", fontSize = 12.sp, color = colors.onSurfaceVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.users.forEach { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.surfaceContainer)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val memberStrings = LocalDeskStrings.current
                                val badge = buildString {
                                    if (user.isHost) append("👑 ")
                                    append(user.username.ifBlank { memberStrings("听众") })
                                    if (user.userId == state.userId) append(memberStrings(" (我)"))
                                    if (!user.isConnected) append(memberStrings(" · 离线"))
                                }
                                Text(badge, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                if (state.role == LtRole.HOST && user.userId != state.userId) {
                                    TextButton(onClick = { onTransferHost(user.userId) }) { Text(LocalDeskStrings.current("设房主"), fontSize = 12.sp) }
                                    TextButton(onClick = { onKickUser(user.userId) }) { Text(LocalDeskStrings.current("移出"), fontSize = 12.sp) }
                                }
                            }
                        }
                    }

                    if (state.role == LtRole.HOST) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(LocalDeskStrings.current("自动批准好友加入申请"), modifier = Modifier.weight(1f), fontSize = 13.sp)
                            Switch(checked = state.autoApprove, onCheckedChange = onSetAutoApprove)
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(LocalDeskStrings.current("同步主持人音量"), modifier = Modifier.weight(1f), fontSize = 13.sp)
                            Switch(checked = state.syncVolume, onCheckedChange = onSetSyncVolume)
                        }
                        if (canSuggestCurrent) {
                            OutlinedButton(
                                onClick = onSuggestCurrent,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(999.dp),
                            ) { Text(LocalDeskStrings.current("将我当前歌曲推荐给主持人")) }
                        }
                    }

                    if (state.error.isNotBlank()) {
                        Text(state.error, color = colors.error, fontSize = 12.sp)
                    } else if (state.statusMessage.isNotBlank()) {
                        Text(state.statusMessage, color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }

                    Button(
                        onClick = onLeaveRoom,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(if (state.role == LtRole.HOST) "解散并离开房间" else "离开共同收听房间", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
