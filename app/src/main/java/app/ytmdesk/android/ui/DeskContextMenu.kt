package app.ytmdesk.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text as RawText
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ytmdesk.android.DeskState
import app.ytmdesk.android.DeskViewModel
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.ui.DeskText as Text
import coil3.compose.AsyncImage

internal sealed interface ContextMenuTarget {
    data class Song(val track: Track, val queueIndex: Int? = null) : ContextMenuTarget
    data class Collection(val item: MusicCollection, val onOpen: (() -> Unit)? = null) : ContextMenuTarget
}

internal class ContextMenuController(
    val openTrack: (Track, Int?) -> Unit,
    val openCollection: (MusicCollection, (() -> Unit)?) -> Unit,
    val openArtist: (String, String?) -> Unit = { _, _ -> },
)

internal val LocalContextMenu = staticCompositionLocalOf {
    ContextMenuController(openTrack = { _, _ -> }, openCollection = { _, _ -> })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeskContextMenuSheet(
    target: ContextMenuTarget?,
    state: DeskState,
    vm: DeskViewModel,
    onShowSimilar: (Track) -> Unit,
    onShowComments: (Track) -> Unit,
    onShowLyricsManager: (Track) -> Unit,
    onOpenArtist: ((String, String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    if (target == null) return
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun copyAndToast(url: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("YTM Desk", url))
        Toast.makeText(context, strings("已复制分享链接"), Toast.LENGTH_SHORT).show()
    }

    fun openExternal(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            when (target) {
                is ContextMenuTarget.Song -> {
                    val track = target.track
                    val isDownloaded = state.downloads.any { it.id == track.id }
                    val primaryArtist = track.artist.split(',', '•', '·', '&').firstOrNull()?.trim().orEmpty()
                    val scope = rememberCoroutineScope()
                    var pickingPlaylist by remember(track.id) { mutableStateOf(false) }
                    var loadingPlaylists by remember(track.id) { mutableStateOf(false) }
                    var addingToPlaylist by remember(track.id) { mutableStateOf(false) }
                    var accountPlaylists by remember(track.id) { mutableStateOf<List<MusicCollection>>(emptyList()) }
                    var playlistError by remember(track.id) { mutableStateOf<String?>(null) }

                    BackHandler(enabled = pickingPlaylist) {
                        pickingPlaylist = false
                    }

                    LaunchedEffect(pickingPlaylist) {
                        if (!pickingPlaylist) return@LaunchedEffect
                        loadingPlaylists = true
                        playlistError = null
                        runCatching { vm.editableAccountPlaylists() }
                            .onSuccess { accountPlaylists = it }
                            .onFailure { playlistError = it.message ?: strings("无法读取账号歌单，请先登录") }
                        loadingPlaylists = false
                    }

                    SheetHeader(track.title, track.artist.ifBlank { strings("歌曲") }, track.artwork, isAlbum = false)
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))

                    if (pickingPlaylist) {
                        SheetAction(Glyph.Back, "返回菜单") { pickingPlaylist = false }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        when {
                            loadingPlaylists -> Row(
                                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(10.dp))
                                Text(strings("正在加载账号歌单…"), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            playlistError != null -> Text(
                                playlistError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                            accountPlaylists.isEmpty() -> Text(
                                strings("暂无可编辑的账号歌单，请先登录 YouTube Music"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                            else -> {
                                for (pl in accountPlaylists) {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = !addingToPlaylist) {
                                                addingToPlaylist = true
                                                scope.launch {
                                                    val res = runCatching { vm.addTrackToPlaylist(pl, track) }
                                                    addingToPlaylist = false
                                                    res.onSuccess {
                                                        Toast.makeText(
                                                            context,
                                                            "${strings("已加入歌单")}: ${pl.title}",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                        onDismiss()
                                                    }.onFailure { err ->
                                                        Toast.makeText(
                                                            context,
                                                            err.message ?: strings("加入歌单失败"),
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (pl.artwork.isNotBlank()) {
                                                AsyncImage(
                                                    model = pl.artwork,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.size(40.dp),
                                                )
                                            } else {
                                                PlayerIcon(Glyph.Library, null, MaterialTheme.colorScheme.onSurfaceVariant, 18)
                                            }
                                        }
                                        Column(Modifier.weight(1f)) {
                                            RawText(
                                                pl.title,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (pl.subtitle.isNotBlank()) {
                                                RawText(
                                                    pl.subtitle,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    } else {
                    SheetAction(Glyph.Play, "立即播放") {
                        onDismiss()
                        vm.playRelated(track)
                    }
                    SheetAction(Glyph.Queue, "下一首插队播放") {
                        onDismiss()
                        vm.enqueueNext(track)
                        Toast.makeText(context, strings("已加入下一首播放"), Toast.LENGTH_SHORT).show()
                    }
                    SheetAction(Glyph.Queue, "加入待播清单") {
                        onDismiss()
                        vm.enqueueAppend(track)
                        Toast.makeText(context, strings("已加入待播清单"), Toast.LENGTH_SHORT).show()
                    }
                    SheetAction(Glyph.Library, "将此歌曲加入歌单") {
                        pickingPlaylist = true
                    }
                    SheetAction(Glyph.Search, "相似歌曲推荐") {
                        onDismiss()
                        onShowSimilar(track)
                    }
                    SheetAction(Glyph.Lyrics, "曲目留言") {
                        onDismiss()
                        onShowComments(track)
                    }
                    SheetAction(Glyph.Source, "管理歌词 / 搜词与网易云关联") {
                        onDismiss()
                        onShowLyricsManager(track)
                    }
                    SheetAction(
                        if (isDownloaded) Glyph.Check else Glyph.Download,
                        if (isDownloaded) "已保存离线" else "下载离线听",
                        enabled = !isDownloaded && state.downloading == null,
                    ) {
                        onDismiss()
                        vm.downloadTrack(track)
                    }

                    val songPinKey = "track:${track.id}"
                    val songPinned = vm.isShortcutPinned(songPinKey)
                    SheetAction(
                        glyph = if (songPinned) Glyph.Close else Glyph.Follow,
                        label = if (songPinned) "取消首页置顶" else "置顶到首页",
                    ) {
                        vm.togglePinShortcut(songPinKey, track.title, track.artist, track.artwork)
                        Toast.makeText(context, strings(if (songPinned) "已取消首页置顶" else "已置顶到首页"), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }

                    val qIndex = target.queueIndex
                    if (qIndex != null && !state.remotePlayback && state.queue.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        if (state.index >= 0 && qIndex > state.index + 1) {
                            SheetAction(Glyph.Follow, "置顶到下一首播放") {
                                onDismiss()
                                vm.moveQueueItem(qIndex, state.index + 1)
                            }
                        }
                        if (qIndex > 0) {
                            SheetAction(Glyph.Follow, "置顶到队列最前") {
                                onDismiss()
                                vm.moveQueueItem(qIndex, 0)
                            }
                            SheetAction(Glyph.Queue, "队列中上移一位") {
                                onDismiss()
                                vm.moveQueueItem(qIndex, qIndex - 1)
                            }
                        }
                        if (qIndex < state.queue.lastIndex) {
                            SheetAction(Glyph.Queue, "队列中下移一位") {
                                onDismiss()
                                vm.moveQueueItem(qIndex, qIndex + 1)
                            }
                        }
                        if (qIndex != state.index) {
                            SheetAction(Glyph.Close, "从队列移除", destructive = true) {
                                onDismiss()
                                vm.removeFromQueue(qIndex)
                            }
                        }
                        if (qIndex < state.queue.lastIndex) {
                            SheetAction(Glyph.Close, "清除后续待播") {
                                onDismiss()
                                vm.clearUpcomingQueue()
                            }
                        }
                    }

                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    val url = "https://music.youtube.com/watch?v=${track.id}"
                    SheetAction(Glyph.More, "复制分享链接") {
                        onDismiss()
                        copyAndToast(url)
                    }
                    SheetAction(Glyph.Play, "在官网 / YouTube Music 打开") {
                        onDismiss()
                        openExternal(url)
                    }
                    if (primaryArtist.isNotBlank()) {
                        if (onOpenArtist != null) {
                            SheetAction(Glyph.Queue, "查看歌手「$primaryArtist」") {
                                onDismiss()
                                onOpenArtist(primaryArtist, track.id.takeIf { it.length == 11 })
                            }
                        }
                        SheetAction(Glyph.Close, "屏蔽艺人「$primaryArtist」", destructive = true) {
                            onDismiss()
                            vm.blockArtist(primaryArtist)
                            Toast.makeText(context, strings("已屏蔽艺人：$primaryArtist"), Toast.LENGTH_SHORT).show()
                        }
                    }
                    }
                }

                is ContextMenuTarget.Collection -> {
                    val col = target.item
                    SheetHeader(col.title, col.subtitle.ifBlank { col.category }, col.artwork, isAlbum = col.isAlbum)
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))

                    target.onOpen?.let { openFn ->
                        SheetAction(Glyph.Library, "打开详情") {
                            onDismiss()
                            openFn()
                        }
                    }
                    SheetAction(Glyph.Play, "立即播放全部") {
                        onDismiss()
                        vm.playCollectionTracks(col, appendOnly = false)
                    }
                    SheetAction(Glyph.Queue, "加入待播清单") {
                        onDismiss()
                        vm.playCollectionTracks(col, appendOnly = true)
                        Toast.makeText(context, strings("正在加入待播清单"), Toast.LENGTH_SHORT).show()
                    }
                    SheetAction(Glyph.Download, "下载全部歌曲", enabled = state.downloading == null) {
                        onDismiss()
                        vm.downloadCollection(col)
                    }

                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    val pinned = vm.isShortcutPinned(col.id)
                    SheetAction(
                        glyph = if (pinned) Glyph.Close else Glyph.Follow,
                        label = if (pinned) "取消首页置顶" else "置顶到首页"
                    ) {
                        vm.togglePinShortcut(col.id, col.title, col.subtitle, col.artwork)
                        Toast.makeText(context, strings(if (pinned) "已取消首页置顶" else "已置顶到首页"), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                    val colUrl = if (col.isPlaylist) {
                        "https://music.youtube.com/playlist?list=${Uri.encode(col.id.removePrefix("VL"))}"
                    } else {
                        "https://music.youtube.com/browse/${Uri.encode(col.id)}"
                    }
                    SheetAction(Glyph.More, "复制分享链接") {
                        onDismiss()
                        copyAndToast(colUrl)
                    }
                    SheetAction(Glyph.Play, "在官网 / YouTube Music 打开") {
                        onDismiss()
                        openExternal(colUrl)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SheetHeader(title: String, subtitle: String, artwork: String, isAlbum: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            PlayerIcon(if (isAlbum) Glyph.Cover else Glyph.Play, null, MaterialTheme.colorScheme.onSurfaceVariant, 20)
            if (artwork.isNotBlank()) {
                AsyncImage(artwork, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.weight(1f)) {
            RawText(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RawText(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SheetAction(
    glyph: Glyph,
    label: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val color: Color = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PlayerIcon(glyph, null, color, 20)
        Text(label, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
