package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.material3.Text as RawText

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ytmdesk.android.DeskState
import app.ytmdesk.android.DeskViewModel
import app.ytmdesk.android.TrackRow
import app.ytmdesk.android.catalog.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LibraryBrowser(vm: DeskViewModel, state: DeskState, collection: MusicCollection?,
    open: (MusicCollection) -> Unit, modifier: Modifier, initialCategory: LibraryCategory,
    close: () -> Unit, signIn: () -> Unit, openDownloads: () -> Unit = {},
    onCategoryChange: (LibraryCategory) -> Unit = {},
    backEnabled: Boolean = true,
    columns: Int = 2, compact: Boolean = false) {
    val scope = rememberCoroutineScope()
    var category by remember(initialCategory) { mutableStateOf(initialCategory) }
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var page by remember(collection?.key, category) { mutableStateOf<CatalogPage?>(null) }
    var busy by remember(collection?.key, category) { mutableStateOf(false) }
    var notice by remember(collection?.key, category) { mutableStateOf<String?>(null) }
    var shuffleRequested by remember(collection?.key) { mutableStateOf(false) }
    var rename by remember(collection?.key) { mutableStateOf(false) }
    var displayTitle by remember(collection?.key) { mutableStateOf(collection?.title.orEmpty()) }
    var removeTrack by remember(collection?.key) { mutableStateOf<Track?>(null) }
    var newPlaylist by remember { mutableStateOf(false) }
    var playlistTitle by remember { mutableStateOf("") }
    suspend fun load(token: String? = null) {
        busy = true
        notice = null
        try {
            val next = if (collection != null) vm.collectionPage(collection, token) else vm.libraryPage(category, token)
            val base = page.takeIf { token != null }
            page = next.copy(tracks = (base?.tracks.orEmpty() + next.tracks).distinctBy { it.id },
                collections = (base?.collections.orEmpty() + next.collections).distinctBy { it.key },
                shelves = next.shelves.ifEmpty { base?.shelves.orEmpty() },
                editable = next.editable || base?.editable == true,
                playlistEntryIds = base?.playlistEntryIds.orEmpty() + next.playlistEntryIds,
                continuation = next.continuation.takeUnless { it == token })
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (page == null) notice = "读取失败，请检查网络和登录状态。"
        }
        finally { busy = false }
    }
    fun editPlaylist(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                action()
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice = "无法更新歌单，请检查网络和编辑权限。"
            } finally {
                busy = false
            }
        }
    }
    val isLocal = collection == null && category == LibraryCategory.Local
    val signedIn by vm.signedInState.collectAsStateWithLifecycle()
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    var permissionGranted by remember { mutableStateOf(vm.hasLocalMusicPermission()) }
    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted || vm.hasLocalMusicPermission()
        scope.launch { load() }
    }
    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            vm.addLocalMusicFolder(uri.toString())
            scope.launch { load() }
        }
    }
    var filterText by remember(collection?.key) { mutableStateOf("") }
    var onlyOffline by remember(collection?.key, category) { mutableStateOf(false) }
    val downloadedIds = remember(state.downloads) { state.downloads.mapTo(hashSetOf()) { it.id } }
    BackHandler(enabled = backEnabled && collection != null && filterText.isNotEmpty()) {
        filterText = ""
    }
    var autoPagesLoaded by remember(collection?.key) { mutableIntStateOf(0) }
    LaunchedEffect(collection?.key, category, signedIn, options.localMusicFolders, state.isOffline) {
        if (collection != null || signedIn || isLocal || state.isOffline) load()
        else page = null
    }
    LaunchedEffect(collection?.key, page?.continuation, busy) {
        val nextTok = page?.continuation ?: return@LaunchedEffect
        if (collection != null && !busy && autoPagesLoaded < 15) {
            autoPagesLoaded++
            load(nextTok)
        }
    }
    LaunchedEffect(collection?.key, shuffleRequested, state.remotePlayback) {
        if (collection == null || !shuffleRequested) return@LaunchedEffect
        try {
            if (!state.remotePlayback) {
                notice = null
                val tracks = vm.allCollectionTracks(collection, page?.tracks.orEmpty(), page?.continuation)
                vm.playShuffledCollection(tracks)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "无法加载完整歌单，请重试随机播放。" }
        finally { shuffleRequested = false }
    }
    val isRecap = collection == null && category == LibraryCategory.Recap
    val matchingRecaps = if (isRecap) vm.homeRecaps.collectAsStateWithLifecycle().value else emptyList()
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        val strings = LocalDeskStrings.current
        if (collection != null || !compact) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlayerButton(Glyph.Back, "返回", colors.onBackground, onClick = close)
                Text(collection?.category ?: "音乐库", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (collection != null) {
                    val isPinned = options.pinnedShortcuts.any { it.startsWith("${collection.id}|") }
                    FilterChip(
                        selected = isPinned,
                        onClick = {
                            vm.togglePinShortcut(collection.id, displayTitle.ifBlank { collection.title }, collection.subtitle.ifBlank { collection.category }, collection.artwork)
                            android.widget.Toast.makeText(
                                context,
                                strings(if (isPinned) "已取消首页置顶" else "已置顶到首页"),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        },
                        label = { Text(if (isPinned) "已置顶" else "置顶", fontSize = 12.sp) },
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
            }
        }
        if (collection == null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryCategory.entries.forEach { value ->
                    FilterChip(
                        value == category,
                        onClick = {
                            category = value
                            onCategoryChange(value)
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(50),
                        modifier = if (compact) Modifier.height(30.dp) else Modifier,
                        label = { Text(value.title, maxLines = 1, fontSize = if (compact) 12.sp else 13.sp) },
                    )
                }
                if (category == LibraryCategory.Playlists && vm.librarySignedIn) {
                    TextButton(
                        onClick = { newPlaylist = true },
                        enabled = !busy,
                        modifier = if (compact) Modifier.height(30.dp) else Modifier,
                        contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 0.dp) else ButtonDefaults.TextButtonContentPadding,
                    ) { Text(LocalDeskStrings.current("新建"), fontSize = if (compact) 12.sp else 14.sp) }
                }
            }
        }
        if (collection == null && !signedIn && !isRecap && !isLocal && !state.isOffline) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("未登录账号", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("登录 YouTube Music 同步歌单与赞过的音乐", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = signIn) { Text("登录 YouTube Music") }
                        OutlinedButton(onClick = openDownloads) { Text("已下载曲库") }
                    }
                }
            }
            return
        }
        if (busy || shuffleRequested) LinearProgressIndicator(Modifier.fillMaxWidth())
        val rows = page
        val songs = rows?.tracks.orEmpty()
        val rawCollections = (rows?.collections.orEmpty() + matchingRecaps).distinctBy(MusicCollection::key)
        val pinnedOrder = remember(options.pinnedShortcuts) {
            options.pinnedShortcuts.mapIndexedNotNull { idx, entry ->
                val id = entry.substringBefore('|')
                if (id.isNotBlank() && !id.startsWith("track:")) id to idx else null
            }.toMap()
        }
        val collections = remember(rawCollections, pinnedOrder) {
            if (pinnedOrder.isEmpty()) rawCollections
            else rawCollections.sortedBy { pinnedOrder[it.id] ?: Int.MAX_VALUE }
        }
        val visibleSongs = remember(songs, filterText, onlyOffline, downloadedIds) {
            val q = filterText.trim().lowercase()
            songs.filter { song ->
                val matchesQuery = q.isEmpty() || song.title.lowercase().contains(q) || song.artist.lowercase().contains(q)
                val matchesOffline = !onlyOffline || song.id in downloadedIds || song.id.startsWith("local:")
                matchesQuery && matchesOffline
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            if (collection == null) item("library-quick-cards") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = { open(MusicCollection("VLLM", "喜欢的歌曲", "自动播放列表", "")) },
                        shape = RoundedCornerShape(if (compact) 12.dp else 16.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 7.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(if (compact) 26.dp else 34.dp).clip(RoundedCornerShape(8.dp)).background(colors.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                                PlayerIcon(Glyph.Library, null, colors.primary, if (compact) 15 else 18)
                            }
                            Text("喜欢的歌曲", fontWeight = FontWeight.SemiBold, fontSize = if (compact) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Surface(
                        onClick = openDownloads,
                        shape = RoundedCornerShape(if (compact) 12.dp else 16.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 7.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(if (compact) 26.dp else 34.dp).clip(RoundedCornerShape(8.dp)).background(colors.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                                PlayerIcon(Glyph.Download, null, colors.primary, if (compact) 15 else 18)
                            }
                            if (compact) {
                                Text("离线下载 · ${state.downloads.size} 首", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Column {
                                    Text("离线下载", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${state.downloads.size} 首", fontSize = 11.sp, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            if (isLocal) item("local-header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!permissionGranted) {
                            FilledTonalButton(onClick = {
                                val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
                                audioPermLauncher.launch(perm)
                            }) { Text(LocalDeskStrings.current("授予本机音频读取权限")) }
                        }
                        OutlinedButton(onClick = { folderPickerLauncher.launch(null) }) { Text(LocalDeskStrings.current("添加文件夹")) }
                        OutlinedButton(onClick = { scope.launch { load() } }, enabled = !busy) { Text(LocalDeskStrings.current("重新扫描")) }
                    }
                    if (songs.size > 1) {
                        TextButton(onClick = { vm.playShuffledCollection(songs) }, enabled = state.ready && !state.remotePlayback) {
                            Text("随机播放本机歌曲 · ${songs.size} 首")
                        }
                    }
                    if (options.localMusicFolders.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            options.localMusicFolders.forEach { folderUri ->
                                val label = Uri.parse(folderUri).lastPathSegment?.substringAfterLast(':') ?: "自定义目录"
                                InputChip(
                                    selected = true,
                                    onClick = { vm.removeLocalMusicFolder(folderUri) },
                                    label = { Text("$label ✕") },
                                )
                            }
                        }
                    }
                    if (songs.isEmpty() && !busy) {
                        Text(
                            if (permissionGranted) "暂未扫描到本机音频文件，可尝试添加自定义音乐文件夹。"
                            else "授权音频权限或添加音乐文件夹后，可直接在此播放手机里的 MP3 / FLAC / M4A 等本地音频。",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (isRecap) item("recap-link") {
                LocalRecapPanel(vm)
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(LocalDeskStrings.current("详细听歌统计"), style = MaterialTheme.typography.titleMedium)
                        DetailedStatsGroup(vm)
                    }
                }
                OutlinedButton(onClick = { runCatching { uriHandler.openUri("https://music.youtube.com/recap") } }) {
                    Text(LocalDeskStrings.current("在 YouTube Music 查看完整 Recap"))
                }
            }
            if (collection != null) item("collection-hero") {
                val hero = collection.copy(title = displayTitle,
                    artwork = collection.artwork.ifBlank { songs.firstOrNull()?.artwork.orEmpty() })
                val canEdit = collection.isPlaylist && rows?.editable == true && vm.librarySignedIn
                val officialUrl = when {
                    collection.isArtist -> "https://music.youtube.com/channel/${collection.id}"
                    collection.isPlaylist -> Uri.parse("https://music.youtube.com/playlist").buildUpon()
                        .appendQueryParameter("list", collection.id.removePrefix("VL")).build().toString()
                    else -> null
                }
                if (collection.isArtist) {
                    val artistShelves = rows?.shelves.orEmpty()
                    val allArtistTracks = remember(artistShelves, songs) {
                        (songs + artistShelves.flatMap { it.tracks }).distinctBy { it.id }
                    }
                    ArtistHeroCard(
                        item = hero,
                        songCount = songs.size,
                        playEnabled = state.ready && allArtistTracks.isNotEmpty() && !shuffleRequested,
                        onPlayAll = {
                            val list = visibleSongs.ifEmpty { allArtistTracks }
                            list.firstOrNull()?.let { vm.play(it, list) }
                        },
                        onShuffle = {
                            if (allArtistTracks.isNotEmpty()) vm.playShuffledCollection(allArtistTracks)
                            else shuffleRequested = true
                        },
                        onRadio = {
                            allArtistTracks.firstOrNull()?.let { vm.playRelated(it) }
                        },
                        onOpenOfficial = officialUrl?.let { url -> { runCatching { uriHandler.openUri(url) } } },
                        compact = compact,
                    )
                } else {
                CollectionHero(hero, playEnabled = state.ready && songs.isNotEmpty() && !shuffleRequested,
                    onPlay = { songs.firstOrNull()?.let { vm.play(it, songs) } },
                    onShuffle = { shuffleRequested = true },
                    shuffleEnabled = state.ready && !state.remotePlayback && !busy && !shuffleRequested &&
                        (songs.size > 1 || rows?.continuation != null),
                    downloading = state.downloading != null,
                    onDownload = { vm.downloadCollection(collection) },
                    showDownload = collection.isPlaylist || collection.isAlbum,
                    downloadEnabled = !state.remotePlayback && songs.isNotEmpty(),
                    onCancel = vm::cancelDownload,
                    onShare = officialUrl?.let { url -> {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
                        context.startActivity(Intent.createChooser(intent, "分享歌单"))
                    } },
                    onOpenOfficial = officialUrl?.let { url -> { runCatching { uriHandler.openUri(url) } } },
                    onRename = if (canEdit) {{ playlistTitle = displayTitle; rename = true }} else null,
                    onAdd = if (canEdit && state.current != null) {
                        {
                            scope.launch {
                                busy = true
                                try { vm.addCurrentToPlaylist(collection); load(); if (notice == null) notice = "已添加当前歌曲" }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { notice = "添加失败，请确认你可以编辑这个歌单。" }
                                finally { busy = false }
                            }
                        }
                    } else null,
                    busy = busy,
                    compact = compact)
                }
                if (state.downloading != null && state.batchDownloadTotal > 0) {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { (state.batchDownloadDone.toFloat() / state.batchDownloadTotal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "正在离线下载 ${state.batchDownloadDone} / ${state.batchDownloadTotal} 首",
                            color = colors.primary,
                            fontSize = 12.sp,
                        )
                    }
                } else {
                    state.offlineNotice?.let { Text(it, Modifier.padding(top = 8.dp), color = colors.onSurfaceVariant) }
                }
            }
            notice?.let { message -> item { Text(message, color = colors.primary) } }
            if (rows == null && !busy && (collection != null || vm.librarySignedIn)) item {
                TextButton(onClick = { scope.launch { load() } }) { Text(LocalDeskStrings.current("重新加载")) }
            }
            if (rows != null && songs.isEmpty() && collections.isEmpty() && !busy) item {
                Text(when {
                    collection?.isAlbum == true -> "暂未找到这张专辑的曲目。"
                    isRecap -> "账号暂未返回可显示的 Recap 歌单。"
                    else -> "这里还没有内容。"
                })
                if (collection != null && rows.continuation == null)
                    TextButton(onClick = { scope.launch { load() } }) { Text(LocalDeskStrings.current("重新加载")) }
            }
            if (collection == null && category == LibraryCategory.Songs && songs.isNotEmpty()) item("liked-offline-filter") {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BrowseSectionTitle(
                        if (onlyOffline) "歌曲 · ${visibleSongs.size} / ${songs.size} 首" else "歌曲 · ${songs.size} 首",
                        compact = compact,
                    )
                    FilterChip(
                        selected = onlyOffline,
                        onClick = { onlyOffline = !onlyOffline },
                        label = { Text("仅看已离线", fontSize = 12.sp) },
                    )
                }
            }
            if (collection != null && songs.isNotEmpty()) item("track-list-title") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val isArtist = collection.isArtist
                        BrowseSectionTitle(
                            when {
                                isArtist && (filterText.isNotBlank() || onlyOffline) -> "全部歌曲 · ${visibleSongs.size} / ${songs.size} 首"
                                isArtist && rows?.continuation == null -> "全部歌曲 · ${songs.size} 首"
                                isArtist -> "全部歌曲 · ${songs.size} 首…"
                                filterText.isNotBlank() || onlyOffline -> "歌曲 · ${visibleSongs.size} / ${songs.size} 首"
                                rows?.continuation == null -> "歌曲 · ${songs.size} 首"
                                else -> "歌曲 · ${songs.size} 首…"
                            },
                            compact = compact,
                        )
                        FilterChip(
                            selected = onlyOffline,
                            onClick = { onlyOffline = !onlyOffline },
                            label = { Text("仅看已离线", fontSize = 12.sp) },
                        )
                    }
                    OutlinedTextField(
                        value = filterText,
                        onValueChange = { filterText = it.take(80) },
                        singleLine = true,
                        placeholder = {
                            Text(
                                LocalDeskStrings.current(if (collection.isArtist) "搜索该歌手的歌曲…" else "在歌单内搜索歌曲或歌手…"),
                                fontSize = 13.sp,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(999.dp),
                    )
                }
            }
            itemsIndexed(visibleSongs, key = { _, song -> song.id }) { index, song ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (collection != null) Text("${index + 1}", Modifier.width(30.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        TrackRow(song, song.id == state.current?.id, state.ready && !shuffleRequested) { vm.play(song, visibleSongs) }
                    }
                    val entryId = rows?.playlistEntryIds?.get(song.id)
                    if (collection != null && rows?.editable == true && entryId != null && vm.librarySignedIn) {
                        var menu by remember { mutableStateOf(false) }
                        val previousId = songs.getOrNull(index - 1)?.let { rows.playlistEntryIds[it.id] }
                        val followingId = songs.getOrNull(index + 2)?.let { rows.playlistEntryIds[it.id] }
                        val canMoveDown = index < songs.lastIndex &&
                            (followingId != null || index == songs.lastIndex - 1 && rows.continuation == null)
                        Box {
                            PlayerButton(Glyph.More, "编辑歌单曲目", colors.onSurfaceVariant, !busy) { menu = true }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(LocalDeskStrings.current("向上移动")) }, enabled = previousId != null, onClick = {
                                    menu = false
                                    previousId?.let { editPlaylist { vm.movePlaylistTrack(collection, entryId, it) } }
                                })
                                DropdownMenuItem(text = { Text(LocalDeskStrings.current("向下移动")) }, enabled = canMoveDown, onClick = {
                                    menu = false
                                    editPlaylist { vm.movePlaylistTrack(collection, entryId, followingId) }
                                })
                                DropdownMenuItem(text = { Text(LocalDeskStrings.current("从歌单移除")) }, onClick = { menu = false; removeTrack = song })
                            }
                        }
                    }
                }
            }
            items(collections.chunked(columns), key = { it.first().key }) { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    group.forEach { item -> CollectionTile(item, Modifier.weight(1f)) { open(item) } }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            rows?.continuation?.let { token ->
                item { TextButton(enabled = !busy && !shuffleRequested, onClick = { scope.launch { load(token) } }) { Text(LocalDeskStrings.current("加载更多")) } }
            }
            if (collection?.isArtist == true && rows?.shelves?.isNotEmpty() == true) {
                itemsIndexed(rows.shelves, key = { idx, sh -> "artist-shelf:$idx:${sh.title}" }) { _, shelf ->
                    HomeRecommendationShelf(
                        shelf = shelf,
                        play = { track, list -> vm.play(track, list) },
                        open = open,
                        cardWidthDp = if (compact) 108 else 144,
                        compact = compact,
                    )
                }
            }
        }
    }
    if (rename && collection != null) AlertDialog(onDismissRequest = { rename = false }, title = { Text(LocalDeskStrings.current("重命名歌单")) },
        text = { OutlinedTextField(playlistTitle, { playlistTitle = it.take(120) }, label = { Text(LocalDeskStrings.current("歌单名称")) }, singleLine = true) },
        confirmButton = { TextButton(enabled = playlistTitle.isNotBlank(), onClick = {
            val title = playlistTitle.trim()
            rename = false
            editPlaylist { vm.renamePlaylist(collection, title); displayTitle = title }
        }) { Text(LocalDeskStrings.current("保存")) } },
        dismissButton = { TextButton(onClick = { rename = false }) { Text(LocalDeskStrings.current("取消")) } })
    val pendingRemoval = removeTrack
    if (pendingRemoval != null && collection != null) AlertDialog(
        onDismissRequest = { removeTrack = null }, title = { Text(LocalDeskStrings.current("从歌单移除歌曲")) },
        text = { RawText(pendingRemoval.title) },
        confirmButton = { TextButton(onClick = {
            removeTrack = null
            page?.playlistEntryIds?.get(pendingRemoval.id)?.let { entryId ->
                editPlaylist { vm.removePlaylistTrack(collection, pendingRemoval, entryId) }
            }
        }) { Text(LocalDeskStrings.current("移除")) } },
        dismissButton = { TextButton(onClick = { removeTrack = null }) { Text(LocalDeskStrings.current("取消")) } })
    if (newPlaylist) AlertDialog(onDismissRequest = { newPlaylist = false }, title = { Text(LocalDeskStrings.current("新建歌单")) },
        text = { OutlinedTextField(playlistTitle, { playlistTitle = it.take(120) }, label = { Text(LocalDeskStrings.current("歌单名称")) }, singleLine = true) },
        confirmButton = { TextButton(enabled = playlistTitle.isNotBlank(), onClick = {
            val name = playlistTitle.trim()
            newPlaylist = false
            scope.launch {
                busy = true
                try { vm.createPlaylist(name); playlistTitle = ""; load(); if (notice == null) notice = "已新建歌单" }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { notice = "创建失败，请检查账号和网络。" }
                finally { busy = false }
            }
        }) { Text(LocalDeskStrings.current("创建")) } },
        dismissButton = { TextButton(onClick = { newPlaylist = false }) { Text(LocalDeskStrings.current("取消")) } })
}

@Composable
private fun LocalRecapPanel(vm: DeskViewModel) {
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    var quarterly by remember { mutableStateOf(false) }
    val summary by produceState<LocalRecap?>(null, quarterly) {
        value = null
        value = try { vm.localRecap(quarterly) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(LocalDeskStrings.current("本机听歌回顾"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!quarterly, onClick = { quarterly = false }, label = { Text(LocalDeskStrings.current("今年")) })
                FilterChip(quarterly, onClick = { quarterly = true }, label = { Text(LocalDeskStrings.current("本季")) })
            }
            val result = summary
            if (result != null) {
                if (result.plays == 0L) Text(LocalDeskStrings.current("更新后播放的歌曲会计入本机回顾。"))
                else {
                    Text("累计播放 ${result.plays} 次")
                    if (result.tracks.isNotEmpty()) Text(LocalDeskStrings.current("常听歌曲 · ") + result.tracks.joinToString("、"))
                    if (result.artists.isNotEmpty()) Text(LocalDeskStrings.current("常听艺人 · ") + result.artists.joinToString("、"))
                    TextButton(onClick = {
                        val body = buildString {
                            appendLine(strings(if (quarterly) "YTM Desk · 本季听歌回顾" else "YTM Desk · 年度听歌回顾"))
                            appendLine(strings("累计播放 ${result.plays} 次"))
                            if (result.tracks.isNotEmpty()) appendLine(strings("常听歌曲 · " + result.tracks.joinToString("、")))
                            if (result.artists.isNotEmpty()) appendLine(strings("常听艺人 · " + result.artists.joinToString("、")))
                        }
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
                        context.startActivity(Intent.createChooser(intent, strings("分享本机听歌回顾")))
                    }) { Text(LocalDeskStrings.current("分享回顾")) }
                }
            }
        }
    }
}

@Composable
private fun ArtistHeroCard(
    item: MusicCollection,
    songCount: Int,
    playEnabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onRadio: () -> Unit,
    onOpenOfficial: (() -> Unit)?,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(if (compact) 16.dp else 22.dp)).background(
            Brush.verticalGradient(listOf(colors.primary.copy(alpha = .24f), colors.surface))
        ).padding(if (compact) 10.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)) {
            CollectionCover(item, Modifier.size(if (compact) 62.dp else 96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                RawText(item.title, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) {
                    RawText(item.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
                if (songCount > 0) {
                    Text("全部歌曲 · $songCount 首", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onPlayAll,
                enabled = playEnabled,
                modifier = if (compact) Modifier.height(34.dp) else Modifier,
                contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 0.dp) else ButtonDefaults.ContentPadding,
            ) {
                PlayerIcon(Glyph.Play, null, if (playEnabled) colors.onPrimary else colors.onSurfaceVariant, 16)
                Spacer(Modifier.width(5.dp))
                Text(LocalDeskStrings.current("播放全部"), fontSize = if (compact) 12.sp else 14.sp)
            }
            FilledTonalButton(
                onClick = onShuffle,
                enabled = playEnabled,
                modifier = if (compact) Modifier.height(34.dp) else Modifier,
                contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 0.dp) else ButtonDefaults.ContentPadding,
            ) {
                PlayerIcon(Glyph.Shuffle, null, if (playEnabled) colors.onSecondaryContainer else colors.onSurfaceVariant, 16)
                Spacer(Modifier.width(5.dp))
                Text(LocalDeskStrings.current("随机播放"), fontSize = if (compact) 12.sp else 14.sp)
            }
            OutlinedButton(
                onClick = onRadio,
                enabled = playEnabled,
                modifier = if (compact) Modifier.height(34.dp) else Modifier,
                contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 0.dp) else ButtonDefaults.ContentPadding,
            ) {
                Text(LocalDeskStrings.current("电台"), fontSize = if (compact) 12.sp else 14.sp)
            }
            if (onOpenOfficial != null) {
                TextButton(
                    onClick = onOpenOfficial,
                    modifier = if (compact) Modifier.height(34.dp) else Modifier,
                    contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 0.dp) else ButtonDefaults.TextButtonContentPadding,
                ) { Text(LocalDeskStrings.current("官网主页"), fontSize = if (compact) 12.sp else 14.sp) }
            }
        }
    }
}

@Composable
private fun CollectionHero(item: MusicCollection, playEnabled: Boolean, onPlay: () -> Unit,
    onShuffle: () -> Unit, shuffleEnabled: Boolean,
    downloading: Boolean, onDownload: () -> Unit, showDownload: Boolean, downloadEnabled: Boolean, onCancel: () -> Unit,
    onShare: (() -> Unit)?, onOpenOfficial: (() -> Unit)?,
    onRename: (() -> Unit)?, onAdd: (() -> Unit)?, busy: Boolean, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    var menu by remember(item.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (compact) 16.dp else 22.dp)).background(
        Brush.verticalGradient(listOf(colors.primary.copy(alpha = .18f), colors.surface))
    ).padding(if (compact) 10.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)) {
            CollectionCover(item, Modifier.size(if (compact) 64.dp else 104.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                RawText(item.title, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 3, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank())
                    RawText(item.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
            if (compact) {
                Button(
                    onClick = onPlay,
                    enabled = playEnabled,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    PlayerIcon(Glyph.Play, null, if (playEnabled) colors.onPrimary else colors.onSurfaceVariant, 15)
                    Spacer(Modifier.width(4.dp))
                    Text(LocalDeskStrings.current("播放"), fontSize = 12.sp)
                }
                PlayerButton(Glyph.Shuffle, "随机播放歌单", colors.primary, enabled = shuffleEnabled, onClick = onShuffle)
                if (showDownload) PlayerButton(
                    if (downloading) Glyph.Close else Glyph.Download,
                    if (downloading) "取消下载" else "全部下载离线",
                    if (downloading || downloadEnabled) colors.primary else colors.onSurfaceVariant,
                    enabled = downloading || downloadEnabled,
                    onClick = if (downloading) onCancel else onDownload,
                )
                if (onAdd != null || onRename != null || onShare != null || onOpenOfficial != null) Box {
                    PlayerButton(Glyph.More, "歌单选项", colors.onSurface, !busy) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (onAdd != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("加入当前歌曲")) }, onClick = { menu = false; onAdd() })
                        if (onRename != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("重命名歌单")) }, onClick = { menu = false; onRename() })
                        if (onShare != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("分享歌单")) }, onClick = { menu = false; onShare() })
                        if (onOpenOfficial != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("在 YouTube Music 打开")) },
                            onClick = { menu = false; onOpenOfficial() })
                    }
                }
            }
        }
        if (!compact) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = onPlay, enabled = playEnabled, contentPadding = PaddingValues(horizontal = 13.dp)) {
                PlayerIcon(Glyph.Play, null, if (playEnabled) colors.onPrimary else colors.onSurfaceVariant, 17)
                Spacer(Modifier.width(5.dp))
                Text(LocalDeskStrings.current("播放"))
            }
            PlayerButton(Glyph.Shuffle, "随机播放歌单", colors.primary, enabled = shuffleEnabled, onClick = onShuffle)
            if (showDownload) TextButton(onClick = if (downloading) onCancel else onDownload, enabled = downloading || downloadEnabled) {
                PlayerIcon(if (downloading) Glyph.Close else Glyph.Download, null,
                    if (downloading || downloadEnabled) colors.primary else colors.onSurfaceVariant, 17)
                Spacer(Modifier.width(5.dp))
                Text(if (downloading) "取消下载" else "全部下载离线")
            }
            if (onAdd != null || onRename != null || onShare != null || onOpenOfficial != null) Box {
                PlayerButton(Glyph.More, "歌单选项", colors.onSurface, !busy) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (onAdd != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("加入当前歌曲")) }, onClick = { menu = false; onAdd() })
                    if (onRename != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("重命名歌单")) }, onClick = { menu = false; onRename() })
                    if (onShare != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("分享歌单")) }, onClick = { menu = false; onShare() })
                    if (onOpenOfficial != null) DropdownMenuItem(text = { Text(LocalDeskStrings.current("在 YouTube Music 打开")) },
                        onClick = { menu = false; onOpenOfficial() })
                }
            }
        }
    }
}
