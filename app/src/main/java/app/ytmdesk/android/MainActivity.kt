package app.ytmdesk.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.TextureView
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.auth.AuthTabIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.core.view.WindowCompat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.ytmdesk.android.account.LoginActivity
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.LibraryCategory
import app.ytmdesk.android.catalog.ExploreSection
import app.ytmdesk.android.catalog.SearchSection
import app.ytmdesk.android.connect.DiscordAuthorization
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.core.DeskBackupManager
import app.ytmdesk.android.core.AppUpdateChecker
import app.ytmdesk.android.core.ReleaseUpdateInfo
import app.ytmdesk.android.playback.SmartDownloads
import app.ytmdesk.android.playback.DownloadQuality
import app.ytmdesk.android.ui.LibraryBrowser
import app.ytmdesk.android.ui.ExploreBrowser
import app.ytmdesk.android.ui.CatalogFilters
import app.ytmdesk.android.ui.CastPanel
import app.ytmdesk.android.ui.HomeSearchBar
import app.ytmdesk.android.ui.HomeRecommendationShelf
import app.ytmdesk.android.ui.CollectionShelf
import app.ytmdesk.android.ui.BrowseSectionTitle
import app.ytmdesk.android.ui.DeskBackdrop
import app.ytmdesk.android.ui.DeskBackNavigation
import app.ytmdesk.android.ui.AudioEffectsDialog
import app.ytmdesk.android.ui.AudioQualityDetailDialog
import app.ytmdesk.android.ui.BlockedArtistsSettingsGroup
import app.ytmdesk.android.ui.ContextMenuController
import app.ytmdesk.android.ui.ContextMenuTarget
import app.ytmdesk.android.ui.DeskContextMenuSheet
import app.ytmdesk.android.ui.DiagnosticLogsDialog
import app.ytmdesk.android.ui.FloatingWindowsSettingsGroup
import app.ytmdesk.android.ui.ListenTogetherModal
import app.ytmdesk.android.ui.LocalContextMenu
import app.ytmdesk.android.ui.NeteaseLinkSection
import app.ytmdesk.android.ui.SimilarTracksDialog
import app.ytmdesk.android.ui.TrackCommentsDialog
import app.ytmdesk.android.ui.DeskLanguage
import app.ytmdesk.android.ui.DeskStrings
import app.ytmdesk.android.ui.LocalDeskStrings
import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.material3.Text as RawText
import app.ytmdesk.android.ui.DeskTheme
import app.ytmdesk.android.ui.DeskWindowLayout
import app.ytmdesk.android.ui.ThemeGallery
import app.ytmdesk.android.ui.AppearanceOverridesGroup
import app.ytmdesk.android.ui.StorageBreakdownGroup
import app.ytmdesk.android.ui.NetworkProxyGroup
import app.ytmdesk.android.ui.DetailedStatsGroup
import app.ytmdesk.android.ui.DiscordCustomizationGroup
import app.ytmdesk.android.ui.rememberCoverAccentColor
import app.ytmdesk.android.ui.rememberDeskTypography
import app.ytmdesk.android.ui.ShareLyricsDialog
import app.ytmdesk.android.ui.deskGradient
import androidx.compose.runtime.saveable.rememberSaveable
import app.ytmdesk.android.ui.TranslationSettings
import app.ytmdesk.android.ui.LyricTranslationLanguage
import app.ytmdesk.android.lyrics.romanize
import app.ytmdesk.android.lyrics.ManualLyricResults
import app.ytmdesk.android.lyrics.cleanLyricArtist
import app.ytmdesk.android.lyrics.lyricTitles
import app.ytmdesk.android.ui.DeskSlider
import app.ytmdesk.android.ui.EqualizerPanel
import app.ytmdesk.android.ui.LyricLibraryPanel
import app.ytmdesk.android.ui.LyricClock
import app.ytmdesk.android.ui.TimedLyricList
import app.ytmdesk.android.ui.ScheduledPlaybackSettings
import app.ytmdesk.android.ui.Glyph
import app.ytmdesk.android.ui.PlayerButton
import app.ytmdesk.android.ui.PlayerIcon
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Accent @Composable get() = MaterialTheme.colorScheme.primary
private val Background @Composable get() = MaterialTheme.colorScheme.background
private val Panel @Composable get() = MaterialTheme.colorScheme.surface
private val Ink @Composable get() = MaterialTheme.colorScheme.onSurface
private val Muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

private data class WidgetRouteRequest(
    val nonce: Int,
    val action: String,
    val tab: String = "",
    val collectionId: String = "",
    val collectionTitle: String = "",
    val collectionSubtitle: String = "",
    val collectionArtwork: String = "",
)

class MainActivity : FragmentActivity() {
    private var openPlayerRequest by mutableIntStateOf(0)
    private var widgetRouteRequest by mutableStateOf<WidgetRouteRequest?>(null)
    private var widgetRouteSeq = 0
    private var verifiedBetter by mutableIntStateOf(0)
    private val betterLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) verifiedBetter++
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_OPEN_PLAYER -> openPlayerRequest++
            ACTION_OPEN_THEATER -> {
                widgetRouteRequest = WidgetRouteRequest(++widgetRouteSeq, ACTION_OPEN_THEATER)
            }
            ACTION_OPEN_TAB -> {
                val targetTab = intent.getStringExtra(EXTRA_DESK_TAB).orEmpty()
                if (targetTab.isNotBlank()) {
                    widgetRouteRequest = WidgetRouteRequest(++widgetRouteSeq, ACTION_OPEN_TAB, tab = targetTab)
                }
            }
            ACTION_OPEN_COLLECTION -> {
                val cid = intent.getStringExtra(EXTRA_COLLECTION_ID).orEmpty()
                if (cid.isNotBlank()) {
                    widgetRouteRequest = WidgetRouteRequest(
                        nonce = ++widgetRouteSeq,
                        action = ACTION_OPEN_COLLECTION,
                        collectionId = cid,
                        collectionTitle = intent.getStringExtra(EXTRA_COLLECTION_TITLE).orEmpty().ifBlank { cid },
                        collectionSubtitle = intent.getStringExtra(EXTRA_COLLECTION_SUBTITLE).orEmpty(),
                        collectionArtwork = intent.getStringExtra(EXTRA_COLLECTION_ARTWORK).orEmpty(),
                    )
                }
            }
            ACTION_RECOGNIZE_MUSIC -> {
                val launched = runCatching {
                    startActivity(
                        Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH")
                            .setPackage("com.google.android.googlequicksearchbox"),
                    )
                    true
                }.getOrDefault(false)
                if (!launched) {
                    widgetRouteRequest = WidgetRouteRequest(++widgetRouteSeq, ACTION_RECOGNIZE_MUSIC, tab = "search")
                }
            }
            else -> {
                val fallbackTab = intent.getStringExtra(EXTRA_DESK_TAB).orEmpty()
                if (fallbackTab.isNotBlank()) {
                    widgetRouteRequest = WidgetRouteRequest(++widgetRouteSeq, ACTION_OPEN_TAB, tab = fallbackTab)
                }
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!(application as DeskApplication).preferences.state.value.dailyBetterVerification) return
        if ("Better Lyrics" in getSharedPreferences("lyric-sources", MODE_PRIVATE)
                .getStringSet("disabled", emptySet()).orEmpty()) return
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) return
        val network = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val capabilities = network.getNetworkCapabilities(network.activeNetwork)
        if (capabilities?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) return
        val today = LocalDate.now().toString()
        if (getSharedPreferences("better-verification", MODE_PRIVATE).getString("lastOpened", null) != today)
            openBetterVerification()
    }

    private fun openBetterVerification() {
        getSharedPreferences("better-verification", MODE_PRIVATE).edit()
            .putString("lastOpened", LocalDate.now().toString()).apply()
        betterLauncher.launch(Intent(this, app.ytmdesk.android.lyrics.LyricsAuthActivity::class.java))
    }
    private val discordAuthorization get() = (application as DeskApplication).discordAuthorization
    private val discordAuthLauncher = AuthTabIntent.registerActivityResultLauncher(this) { result ->
        val callback = result.resultUri
        if (result.resultCode == AuthTabIntent.RESULT_OK && callback != null) {
            lifecycleScope.launch { discordAuthorization.complete(callback) }
        } else {
            discordAuthorization.browserClosed()
        }
    }

    private fun authorizeDiscord() {
        val url = discordAuthorization.begin() ?: return
        try {
            AuthTabIntent.Builder().build().launch(discordAuthLauncher, url, DiscordAuthorization.CALLBACK_SCHEME)
        } catch (_: android.content.ActivityNotFoundException) {
            discordAuthorization.browserUnavailable()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLaunchIntent(intent)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { getSharedPreferences("appearance", MODE_PRIVATE) }
            var theme by remember { mutableStateOf(DeskTheme.fromPreference(prefs.getString("theme", null))) }
            var language by remember { mutableStateOf(DeskLanguage.load(this)) }
            val strings = remember(language) { DeskStrings.load(this, language) }
            val deskApp = application as DeskApplication
            val options by deskApp.preferences.state.collectAsStateWithLifecycle()
            val floatingSnap by deskApp.floatingState.collectAsStateWithLifecycle()
            val coverAccent = rememberCoverAccentColor(
                floatingSnap.artwork,
                options.artworkAccent && options.accentOverrideHex.isBlank(),
            )
            val isLight = remember(theme, options.appearanceMode) { theme.isLight(options) }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = isLight
                    isAppearanceLightNavigationBars = isLight
                }
            }
            MaterialTheme(
                colorScheme = remember(theme, options.appearanceMode, options.accentOverrideHex, options.artworkAccent, coverAccent) {
                    theme.colors(options, coverAccent, this)
                },
                typography = rememberDeskTypography(options),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    CompositionLocalProvider(LocalDeskStrings provides strings) {
                        DeskApp(theme = theme, setTheme = { theme = it; prefs.edit().putString("theme", it.id).apply() },
                            verifiedBetter = verifiedBetter, verifyBetter = ::openBetterVerification,
                            language = language, selectLanguage = { language = it; it.save(this) },
                            authorizeDiscord = ::authorizeDiscord, openPlayerRequest = openPlayerRequest,
                            widgetRouteRequest = widgetRouteRequest,
                            onExitToBackground = { if (!moveTaskToBack(true)) finish() })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    companion object {
        internal const val ACTION_OPEN_PLAYER = "app.ytmdesk.android.rewrite.OPEN_PLAYER"
        internal const val ACTION_OPEN_THEATER = "app.ytmdesk.android.rewrite.OPEN_THEATER"
        internal const val ACTION_OPEN_TAB = "app.ytmdesk.android.rewrite.OPEN_TAB"
        internal const val ACTION_OPEN_COLLECTION = "app.ytmdesk.android.rewrite.OPEN_COLLECTION"
        internal const val ACTION_RECOGNIZE_MUSIC = "app.ytmdesk.android.rewrite.RECOGNIZE_MUSIC"
        internal const val EXTRA_DESK_TAB = "desk_tab"
        internal const val EXTRA_COLLECTION_ID = "collection_id"
        internal const val EXTRA_COLLECTION_TITLE = "collection_title"
        internal const val EXTRA_COLLECTION_SUBTITLE = "collection_subtitle"
        internal const val EXTRA_COLLECTION_ARTWORK = "collection_artwork"
    }
}

@Composable
private fun DeskApp(theme: DeskTheme, setTheme: (DeskTheme) -> Unit, language: DeskLanguage,
    selectLanguage: (DeskLanguage) -> Unit, authorizeDiscord: () -> Unit,
    openPlayerRequest: Int, widgetRouteRequest: WidgetRouteRequest?, verifiedBetter: Int, verifyBetter: () -> Unit,
    onExitToBackground: () -> Unit, vm: DeskViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val appOptions by vm.preferences.state.collectAsStateWithLifecycle()
    val connectHost by vm.connectHost.collectAsStateWithLifecycle()
    val listenTogether by vm.listenTogether.collectAsStateWithLifecycle()
    var showListenTogether by rememberSaveable { mutableStateOf(false) }
    var contextTarget by remember { mutableStateOf<ContextMenuTarget?>(null) }
    var contextSimilarTrack by remember { mutableStateOf<Track?>(null) }
    var contextCommentsTrack by remember { mutableStateOf<Track?>(null) }
    var contextLyricsTrack by remember { mutableStateOf<Track?>(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(verifiedBetter) { if (verifiedBetter > 0) vm.retryLyrics() }
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            vm.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshAccount()
        }
        lifecycle.addObserver(observer)
        vm.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose { lifecycle.removeObserver(observer); vm.foreground(false) }
    }
    var tab by rememberSaveable { mutableStateOf("首页") }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var searchSection by rememberSaveable { mutableStateOf(SearchSection.All) }
    var searchScope by rememberSaveable { mutableStateOf("online") }
    var exploreSection by rememberSaveable { mutableStateOf(ExploreSection.Discover) }
    fun resetSearch() {
        query = ""
        searchSection = SearchSection.All
        searchScope = "online"
        if (submittedQuery != null) {
            submittedQuery = null
            vm.home()
        }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var lyricsPage by rememberSaveable { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var downloads by rememberSaveable { mutableStateOf(false) }
    var downloadsReturnToLibrary by rememberSaveable { mutableStateOf(false) }
    var library by rememberSaveable { mutableStateOf(false) }
    var libraryCategory by rememberSaveable { mutableStateOf(LibraryCategory.Playlists) }
    var collectionTrail by remember { mutableStateOf(emptyList<MusicCollection>()) }
    var searchFocused by remember { mutableStateOf(false) }
    var searchClearFocusNonce by remember { mutableIntStateOf(0) }
    val collection = collectionTrail.lastOrNull()
    val openCollection: (MusicCollection) -> Unit = { collectionTrail = DeskBackNavigation.pushCollection(collectionTrail, it) }
    val ctxController = remember(vm) {
        ContextMenuController(
            openTrack = { track, qIdx -> contextTarget = ContextMenuTarget.Song(track, qIdx) },
            openCollection = { col, onOpen -> contextTarget = ContextMenuTarget.Collection(col, onOpen) },
            openArtist = { artistName, vid ->
                vm.openArtistPage(artistName, vid) { artistCol ->
                    expanded = false
                    lyricsPage = false
                    collectionTrail = DeskBackNavigation.pushCollection(collectionTrail, artistCol)
                }
            },
        )
    }
    val collections by vm.catalogCollections.collectAsStateWithLifecycle()
    val homeFeed by vm.homeFeed.collectAsStateWithLifecycle()
    val searchMeta by vm.searchMeta.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()
    val rawHomeShelves = homeFeed?.shelves.orEmpty()
    val orderedHomeShelves = remember(rawHomeShelves, appOptions.homeSectionOrder) {
        val customOrder = appOptions.homeSectionOrder.split('\n').filter { it.isNotBlank() }
        if (customOrder.isEmpty()) rawHomeShelves
        else rawHomeShelves.sortedBy { shelf ->
            customOrder.indexOf(shelf.title).takeIf { it >= 0 } ?: Int.MAX_VALUE
        }
    }
    var editHomeOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val exportScope = rememberCoroutineScope()
    var exportingDiagnostics by remember { mutableStateOf(false) }
    val diagnosticFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { destination ->
        if (destination != null) {
            exportingDiagnostics = true
            exportScope.launch {
                try {
                    Diagnostics.export(context.applicationContext, destination)
                    android.widget.Toast.makeText(context, strings("诊断日志已导出"), android.widget.Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Diagnostics.record("diagnostics.export.failed", error)
                    android.widget.Toast.makeText(context, strings("无法导出诊断日志，请选择其他保存位置。"), android.widget.Toast.LENGTH_LONG).show()
                } finally {
                    exportingDiagnostics = false
                }
            }
        }
    }
    fun exportDiagnostics() {
        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss"))
        try {
            diagnosticFile.launch("YTM-Desk-diagnostics-$timestamp.txt")
        } catch (error: android.content.ActivityNotFoundException) {
            Diagnostics.record("diagnostics.picker.unavailable", error)
            android.widget.Toast.makeText(context, strings("设备没有可用的文件保存工具。"), android.widget.Toast.LENGTH_LONG).show()
        }
    }
    var uploadingDiagnostics by remember { mutableStateOf(false) }
    var uploadedUrl by remember { mutableStateOf<String?>(null) }
    fun uploadDiagnostics() {
        if (uploadingDiagnostics) return
        uploadingDiagnostics = true
        exportScope.launch {
            try {
                val url = Diagnostics.upload(context.applicationContext)
                uploadedUrl = url
                android.widget.Toast.makeText(context, strings("诊断日志已上传，链接已复制到剪贴板！"), android.widget.Toast.LENGTH_LONG).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Diagnostics.record("diagnostics.upload.failed", error)
                android.widget.Toast.makeText(context, strings("上传失败。"), android.widget.Toast.LENGTH_LONG).show()
            } finally {
                uploadingDiagnostics = false
            }
        }
    }
    fun shareDiagnostics() {
        try {
            Diagnostics.share(context)
        } catch (error: Exception) {
            Diagnostics.record("diagnostics.share.failed", error)
            android.widget.Toast.makeText(context, strings("无法启动系统分享。"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(vm) { submittedQuery?.let { vm.search(it, searchSection) } }
    LaunchedEffect(openPlayerRequest) {
        if (openPlayerRequest > 0) {
            if (tab == "设备" || tab == "音乐库") tab = "首页"
            settings = false
            accountMenu = false
            showListenTogether = false
            editHomeOpen = false
            contextTarget = null
            collectionTrail = emptyList()
            library = false
            downloadsReturnToLibrary = false
            lyricsPage = false
            expanded = true
        }
    }
    val onHome = tab == "首页" && !(expanded && state.current != null) && !library && collection == null
    var theaterMode by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.current == null) {
        if (state.current == null) {
            expanded = false
            theaterMode = false
            lyricsPage = false
        }
    }
    fun selectTab(label: String) {
        expanded = false
        lyricsPage = false
        theaterMode = false
        downloadsReturnToLibrary = false
        if (label == "首页") {
            resetSearch()
        }
        if (label != "最近") {
            downloads = false
        }
        tab = label
        library = label == "音乐库"
        if (library) libraryCategory = LibraryCategory.Playlists
        collectionTrail = emptyList()
        if (label == "队列") vm.refreshRemoteQueue()
    }
    var searchFocusNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(widgetRouteRequest?.nonce) {
        val req = widgetRouteRequest ?: return@LaunchedEffect
        settings = false
        accountMenu = false
        when (req.action) {
            MainActivity.ACTION_OPEN_THEATER -> {
                if (tab == "设备" || tab == "音乐库") tab = "首页"
                collectionTrail = emptyList()
                library = false
                lyricsPage = false
                expanded = true
                if (state.current != null) theaterMode = true
            }
            MainActivity.ACTION_OPEN_TAB -> {
                theaterMode = false
                expanded = false
                when (req.tab) {
                    "library" -> selectTab("音乐库")
                    "search" -> {
                        selectTab("首页")
                        searchFocusNonce++
                    }
                    "queue" -> selectTab("队列")
                    "recent" -> selectTab("最近")
                }
            }
            MainActivity.ACTION_RECOGNIZE_MUSIC -> {
                theaterMode = false
                expanded = false
                selectTab("首页")
                searchFocusNonce++
            }
            MainActivity.ACTION_OPEN_COLLECTION -> {
                theaterMode = false
                expanded = false
                val col = MusicCollection(
                    id = req.collectionId,
                    title = req.collectionTitle,
                    subtitle = req.collectionSubtitle,
                    artwork = req.collectionArtwork,
                )
                tab = "音乐库"
                library = true
                collectionTrail = listOf(col)
                vm.playCollectionTracks(col)
            }
        }
    }
    val autoUpdater = remember(context) { AppUpdateChecker(context.applicationContext) }
    val autoUpdateScope = rememberCoroutineScope()
    var availableUpdate by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var autoUpdateInstalling by remember { mutableStateOf(false) }
    LaunchedEffect(appOptions.includeBetaUpdates) {
        delay(3_500L)
        while (true) {
            runCatching { autoUpdater.checkForUpdates(appOptions.includeBetaUpdates) }
                .onSuccess { info ->
                    if (info != null && !autoUpdater.isSkipped(info.versionTag)) {
                        availableUpdate = info
                    }
                }
            delay(4L * 60L * 60L * 1000L)
        }
    }
    BackHandler(enabled = true) {
        val navState = DeskBackNavigation.State(
            tab = tab,
            library = library,
            libraryCategory = libraryCategory,
            downloads = downloads,
            downloadsReturnToLibrary = downloadsReturnToLibrary,
            collectionTrail = collectionTrail,
            expanded = expanded,
            lyricsPage = lyricsPage,
            theaterMode = theaterMode,
            hasCurrentTrack = state.current != null,
            searchFocused = searchFocused,
            hasSearchQuery = query.isNotEmpty() || submittedQuery != null,
            hasOpenDialogOrSheet = contextTarget != null ||
                contextSimilarTrack != null ||
                contextCommentsTrack != null ||
                contextLyricsTrack != null ||
                settings ||
                accountMenu ||
                showListenTogether ||
                editHomeOpen ||
                uploadedUrl != null ||
                availableUpdate != null,
        )
        when (DeskBackNavigation.resolveBack(navState)) {
            DeskBackNavigation.Action.DismissOverlay -> {
                when {
                    contextTarget != null -> contextTarget = null
                    contextSimilarTrack != null -> contextSimilarTrack = null
                    contextCommentsTrack != null -> contextCommentsTrack = null
                    contextLyricsTrack != null -> contextLyricsTrack = null
                    uploadedUrl != null -> uploadedUrl = null
                    editHomeOpen -> editHomeOpen = false
                    accountMenu -> accountMenu = false
                    showListenTogether -> showListenTogether = false
                    availableUpdate != null && !autoUpdateInstalling -> availableUpdate = null
                    settings -> settings = false
                }
            }
            DeskBackNavigation.Action.CloseTheaterMode -> theaterMode = false
            DeskBackNavigation.Action.CollapsePlayer -> expanded = false
            DeskBackNavigation.Action.PopCollection -> collectionTrail = collectionTrail.dropLast(1)
            DeskBackNavigation.Action.CloseLibraryOverlay -> library = false
            DeskBackNavigation.Action.ReturnToLibraryFromDownloads -> {
                downloads = false
                downloadsReturnToLibrary = false
                tab = DeskBackNavigation.TAB_LIBRARY
                library = true
            }
            DeskBackNavigation.Action.CloseDownloadsSubView -> {
                downloads = false
                downloadsReturnToLibrary = false
            }
            DeskBackNavigation.Action.ClearSearchFocus -> {
                searchClearFocusNonce++
                searchFocused = false
            }
            DeskBackNavigation.Action.ResetSearch -> {
                searchClearFocusNonce++
                searchFocused = false
                resetSearch()
            }
            DeskBackNavigation.Action.NavigateToHome -> {
                tab = DeskBackNavigation.TAB_HOME
                library = false
                downloads = false
                downloadsReturnToLibrary = false
                collectionTrail = emptyList()
            }
            DeskBackNavigation.Action.ExitToBackground -> onExitToBackground()
        }
    }
    LaunchedEffect(vm) {
        vm.offlineToast.collect { msg ->
            android.widget.Toast.makeText(context, strings(msg), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val downloadedIds = remember(state.downloads) { state.downloads.mapTo(hashSetOf()) { it.id } }
    val offlineUi = remember(state.isOffline, downloadedIds) {
        OfflineUiContext(
            isOffline = state.isOffline,
            downloadedIds = downloadedIds,
            resolveCover = vm::resolveCoverUri,
        )
    }
    CompositionLocalProvider(
        LocalContextMenu provides ctxController,
        LocalOfflineUi provides offlineUi,
        LocalTrackQuickAction provides { track, action, qIdx ->
            when (action) {
                "next" -> vm.enqueueNext(track)
                "remove" -> if (qIdx != null) vm.removeFromQueue(qIdx)
            }
        },
    ) {
    Box(Modifier.fillMaxSize()) {
    DeskBackdrop(
        theme,
        state.current?.let { vm.resolveCoverUri(it.id, it.artwork) }?.takeIf { expanded || (appOptions.ambientGlow && !appOptions.performanceMode) },
        state.playing,
        if (expanded) appOptions.coverBackdropMode else "off",
        Modifier.matchParentSize(),
        ambientGlow = appOptions.ambientGlow,
        performanceMode = appOptions.performanceMode,
    )
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
    val window = DeskWindowLayout.forSize(maxWidth.value, maxHeight.value)
    val compactLandscape = window.sideNavigation && maxHeight < 480.dp
    Row(Modifier.fillMaxSize()) {
    if (window.sideNavigation && !(expanded && compactLandscape)) {
        DeskNavigation(
            tab,
            ::selectTab,
            vertical = true,
            compactRail = window.compactNav,
            modifier = Modifier.width(window.navWidth.dp).fillMaxHeight(),
        )
    }
    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = DeskWindowLayout.MAX_CONTENT_WIDTH.dp).fillMaxSize()) {
        if (collection == null || expanded) Row(Modifier.fillMaxWidth().padding(horizontal = if (compactLandscape) 12.dp else 20.dp, vertical = if (compactLandscape) 0.dp else if (onHome || expanded) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (expanded) PlayerButton(Glyph.Down, "收起播放页", Ink) { expanded = false }
            Column(Modifier.weight(1f)) {
                Text(if (expanded) "正在播放" else tab, fontSize = if (expanded || compactLandscape) 17.sp else 30.sp, fontWeight = FontWeight.Bold)
            }
            if (expanded) {
                if (state.current != null) {
                    FilledTonalButton(
                        onClick = { theaterMode = true },
                        modifier = Modifier.padding(end = 4.dp).height(if (compactLandscape) 32.dp else 36.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    ) { Text("剧院模式", fontSize = 12.sp) }
                }
                PlayerButton(Glyph.More, "播放设置", Ink) { settings = true }
            }
            else {
                val profile by vm.accountProfile.collectAsStateWithLifecycle()
                PlayerButton(Glyph.Group, "共同收听",
                    if (listenTogether.role != app.ytmdesk.android.connect.LtRole.NONE) colors.primary else Ink,
                    active = listenTogether.role != app.ytmdesk.android.connect.LtRole.NONE) { showListenTogether = true }
                PlayerButton(Glyph.Settings, "设置", Ink) { settings = true }
                TextButton(onClick = { accountMenu = true }) {
                    if (profile.avatar.startsWith("https://")) {
                        AsyncImage(profile.avatar, contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp).size(24.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop)
                    }
                    RawText(profile.name.ifBlank { strings("账号") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (state.isOffline) {
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.tertiaryContainer,
                tonalElevation = 1.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlayerIcon(Glyph.Download, null, colors.onTertiaryContainer, 16)
                    Text(
                        if (!state.isOnline) "当前无网络 · 离线模式" else "已开启离线模式",
                        modifier = Modifier.weight(1f),
                        color = colors.onTertiaryContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = {
                            collectionTrail = emptyList()
                            library = false
                            expanded = false
                            tab = DeskBackNavigation.TAB_RECENT
                            downloads = true
                            downloadsReturnToLibrary = false
                        },
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("离线下载", fontSize = 12.sp) }
                    if (state.manualOfflineMode) {
                        FilledTonalButton(
                            onClick = { vm.setManualOfflineMode(false) },
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) { Text("退出离线", fontSize = 12.sp) }
                    }
                }
            }
        } else if (state.isWeakNetwork) {
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.secondaryContainer,
                tonalElevation = 1.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlayerIcon(Glyph.Download, null, colors.onSecondaryContainer, 16)
                    Text(
                        "弱网 · 已自动省流",
                        modifier = Modifier.weight(1f),
                        color = colors.onSecondaryContainer,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = {
                            collectionTrail = emptyList()
                            library = false
                            expanded = false
                            tab = DeskBackNavigation.TAB_RECENT
                            downloads = true
                            downloadsReturnToLibrary = false
                        },
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("已下载曲库", fontSize = 12.sp) }
                    FilledTonalButton(
                        onClick = { vm.setManualOfflineMode(true) },
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) { Text("切离线模式", fontSize = 12.sp) }
                }
            }
        }
        devices.connected?.let { host ->
            val status = if (devices.selectingTrack) "正在切歌 · 可继续选歌" else "正在控制"
            Text("$status · ${host.name}", Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth()
                .clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer)
                .padding(horizontal = 14.dp, vertical = 8.dp), color = colors.onPrimaryContainer, fontSize = 12.sp)
        }
        val lanHandoff by vm.lanHandoff.collectAsStateWithLifecycle()
        if (devices.connected == null) {
            lanHandoff?.let { handoff ->
                Surface(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.secondaryContainer,
                    tonalElevation = 2.dp,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${strings("电脑正在播放")} · ${handoff.hostName}", fontSize = 11.sp, color = colors.onSecondaryContainer.copy(alpha = 0.78f))
                            RawText(handoff.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = colors.onSecondaryContainer)
                        }
                        FilledTonalButton(
                            onClick = vm::handoffFromPc,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text("接力", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = vm::listenPcAsWirelessHeadphone,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text("无线耳机", fontSize = 12.sp) }
                        TextButton(
                            onClick = vm::dismissLanHandoff,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) { RawText("✕", fontSize = 12.sp) }
                    }
                }
            }
        }
        if (devices.connected != null && devices.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (tab != "设备") (devices.error ?: devices.connectionWarning)?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp)) }
        val contentRouteKey = DeskBackNavigation.contentRouteKey(
            tab = tab,
            expanded = expanded,
            hasCurrentTrack = state.current != null,
            library = library,
            collection = collection,
        )
        AnimatedContent(
            targetState = contentRouteKey,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                when {
                    targetState == "expanded" -> (
                        fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                            slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it / 5 } +
                            scaleIn(tween(280, easing = FastOutSlowInEasing), initialScale = 0.96f)
                        ).togetherWith(
                            fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                scaleOut(tween(200, easing = FastOutSlowInEasing), targetScale = 0.97f),
                        )
                    initialState == "expanded" -> (
                        fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                            scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.97f)
                        ).togetherWith(
                            fadeOut(tween(190, easing = FastOutSlowInEasing)) +
                                slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it / 6 },
                        )
                    else -> (
                        fadeIn(tween(210, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(230, easing = FastOutSlowInEasing)) { 14 }
                        ).togetherWith(
                            fadeOut(tween(140, easing = FastOutSlowInEasing)),
                        )
                }
            },
            label = "main_route_transition",
        ) { route ->
        Column(Modifier.fillMaxSize()) {
        if (route == "tab:devices") {
            val cache by vm.desktopLyricsSync.collectAsStateWithLifecycle()
            val options by vm.preferences.state.collectAsStateWithLifecycle()
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            val connected = devices.connected != null
            LaunchedEffect(vm, lifecycle, connected) {
                if (connected) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (isActive) {
                        vm.discover()
                        delay(2500)
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SettingsGroup("共同收听") {
                    Text(
                        when (listenTogether.role) {
                            app.ytmdesk.android.connect.LtRole.HOST -> "正主持房间 (${listenTogether.roomCode}) · ${listenTogether.users.size} 人在线"
                            app.ytmdesk.android.connect.LtRole.GUEST -> "已加入房间 (${listenTogether.roomCode}) · ${listenTogether.users.size} 人同步中"
                            else -> "无论身在何处，都能与好友即时同步享受同一首音乐。"
                        },
                        color = Muted,
                        fontSize = 13.sp,
                    )
                    Button(onClick = { showListenTogether = true }) {
                        Text(if (listenTogether.role != app.ytmdesk.android.connect.LtRole.NONE) "管理共同收听房间" else "打开共同收听")
                    }
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }) {
                        Text("后台保活 / 忽略电池优化")
                    }
                }
                SettingsGroup("被控服务（手机 / 电脑遥控本机）") {
                    SettingsSwitch("允许其他设备发现并控制此手机", options.allowRemoteHost, change = vm::setAllowRemoteHost)
                    if (connectHost.error.isNotBlank()) Text(connectHost.error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    connectHost.pendingConfirm?.let { confirm ->
                        var verifyCode by remember(confirm.requestId) { mutableStateOf("") }
                        var codeMismatch by remember(confirm.requestId) { mutableStateOf(false) }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.primaryContainer.copy(alpha = 0.85f)).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("请输入「${confirm.peerName}」屏幕上显示的 6 位数字配对码：", color = colors.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            SixDigitPinInput(
                                value = verifyCode,
                                onValueChange = { verifyCode = it; codeMismatch = false },
                                isError = codeMismatch,
                            )
                            if (codeMismatch) {
                                Text("配对码不匹配，请核对对方设备显示的 6 位数字。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    modifier = Modifier.weight(1f),
                                    enabled = verifyCode.length == 6,
                                    onClick = {
                                        if (verifyCode == confirm.code) {
                                            vm.decideHostPairing(confirm.requestId, true)
                                        } else {
                                            codeMismatch = true
                                        }
                                    },
                                ) { Text("验证并允许配对") }
                                OutlinedButton(onClick = { vm.decideHostPairing(confirm.requestId, false) }) { Text("拒绝") }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = vm::openHostPairing, enabled = connectHost.pendingConfirm == null) {
                            Text(if (connectHost.pairingOpen) "配对开放中 (${connectHost.pairingRemainingSec}s)" else "生成配对码 (90秒)")
                        }
                    }
                    if (connectHost.notice.isNotBlank()) Text(connectHost.notice, color = Muted, fontSize = 12.sp)
                    if (connectHost.pairedPeers.isNotEmpty()) {
                        Text("已授权控制本机的设备：${connectHost.pairedPeers.joinToString("、")}", color = Muted, fontSize = 12.sp)
                    }
                }
                if (!connected) {
                    val discoverScope = rememberCoroutineScope()
                    val localIp = remember { app.ytmdesk.android.connect.ConnectClient.localLanIp() }
                    var manualIp by rememberSaveable { mutableStateOf("") }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("连接附近的设备（手机 / 电脑）", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { discoverScope.launch { vm.discover() } }, enabled = !devices.busy) { Text("刷新扫描") }
                    }
                    if (!localIp.isNullOrBlank()) {
                        RawText("${strings("本机局域网 IP")}: $localIp", color = Muted, fontSize = 12.sp)
                    }
                    var linkPin by rememberSaveable { mutableStateOf("") }
                    SettingsGroup("输入 6 位配对码连接电脑") {
                        Text("1. 在电脑端打开 YTM Desk Next → 设置 → 设备 → 生成配对码", color = Muted, fontSize = 12.sp)
                        Text("2. 输入电脑端显示的 6 位数字", color = Muted, fontSize = 12.sp)
                        SixDigitPinInput(value = linkPin, onValueChange = { linkPin = it })
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = linkPin.length == 6 && !devices.busy,
                            onClick = { vm.pairWithPin(linkPin) },
                        ) { Text(if (devices.busy) "正在连接…" else "连接") }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("搜不到时可输入电脑 IP（如 192.168.0.118）") },
                        )
                        OutlinedButton(
                            enabled = !devices.busy && manualIp.trim().matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")),
                            onClick = { discoverScope.launch { vm.discoverIp(manualIp) } },
                        ) { Text("直连") }
                    }
                    if (devices.code == null && (devices.hosts.isEmpty() || devices.hosts.none { it.pairing || it.id in devices.pairedHosts })) {
                        Text("设备需连在同一 Wi-Fi / 局域网。首次连接请在目标设备开启配对。", color = Muted)
                    }
                    if (devices.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    devices.code?.let {
                        RawText(it, fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
                        Text("请核对对方设备上显示的数字，并在对方设备确认允许配对。")
                    }
                    if (devices.hosts.isEmpty() && !devices.busy) Text("正在查找附近的手机与电脑…", color = Muted)
                }
                (devices.error ?: devices.connectionWarning)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!connected && devices.code == null) devices.hosts.sortedBy { it.id !in devices.pairedHosts }.forEach { host ->
                    val paired = host.id in devices.pairedHosts
                    val kindTag = if (host.kind == "phone") "手机" else "电脑"
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlayerIcon(if (host.kind == "phone") Glyph.Phone else Glyph.Device, kindTag, Accent, 22)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            RawText("$kindTag · ${host.name}", fontWeight = FontWeight.Bold)
                            Text(if (paired) "已配对" else if (host.pairing) "可以配对" else "请先在对方设备开启配对", color = Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.pair(host) }, enabled = !devices.busy && (paired || host.pairing)) { Text("连接") }
                    }
                }
                SettingsGroup("电脑歌词缓存") {
                    SettingsSwitch("连接后自动同步", options.autoDesktopLyricsSync, change = vm::setAutomaticDesktopLyricsSync)
                    SettingsSwitch("双向同步歌词与收藏", options.shareMobileLibrary, change = vm::setShareMobileLibrary)
                    if (cache.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (cache.message.isNotBlank()) Text(cache.message, color = colors.onSurfaceVariant, fontSize = 13.sp)
                    OutlinedButton(enabled = devices.connected != null && !cache.running, onClick = vm::syncDesktopLyrics) { Text("立即同步") }
                }
                SettingsGroup("双端配置自动同步") {
                    val lanSyncMsg by vm.lanSyncMessage.collectAsStateWithLifecycle()
                    Text("局域网内自动双向合并首页置顶、屏蔽艺人列表与手动校准的歌词时间轴。", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    if (lanSyncMsg.isNotBlank()) Text(lanSyncMsg, color = colors.primary, fontSize = 12.sp)
                    OutlinedButton(onClick = vm::syncWithPcLan) { Text("立即与电脑双向同步") }
                }
                if (devices.connected != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::transferToPhone, enabled = !devices.busy && state.current != null) {
                            Text("在本机续播")
                        }
                        OutlinedButton(onClick = vm::transferToDesktop, enabled = !devices.busy && vm.hasPhoneTrack()) {
                            Text("把本机歌曲转过去播放")
                        }
                    }
                    TextButton(onClick = vm::disconnect, enabled = !devices.busy) { Text("断开，返回本机播放") }
                }
                SettingsGroup("投放到电视") {
                    CastPanel(vm, state)
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_CAST_SETTINGS)) }
                    }) { Text("打开系统无线显示") }
                }
            }
        } else if (route == "expanded" && state.current != null) {
            if (window.sideNavigation) {
                Row(
                    Modifier.weight(1f).fillMaxWidth().padding(
                        horizontal = if (compactLandscape) 10.dp else 12.dp,
                        vertical = if (compactLandscape) 2.dp else 8.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 10.dp else 12.dp),
                ) {
                    NowPlaying(state, vm, theme, Modifier.weight(if (compactLandscape) .42f else .44f).fillMaxHeight(), sideBySide = true)
                    VerticalDivider(Modifier.fillMaxHeight(), color = colors.outlineVariant)
                    LyricsPage(
                        state,
                        devices,
                        vm,
                        theme,
                        Modifier.weight(if (compactLandscape) .58f else .56f).fillMaxHeight(),
                        verifyBetter,
                        sideBySide = true,
                        compactLandscape = compactLandscape,
                    )
                }
            } else {
                MediaPageTabs(lyricsPage) { lyricsPage = it }
                AnimatedContent(
                    targetState = lyricsPage,
                    modifier = Modifier.weight(1f),
                    transitionSpec = {
                        (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)) { if (targetState) it / 5 else -it / 5 } +
                            scaleIn(tween(240, easing = FastOutSlowInEasing), initialScale = 0.97f))
                            .togetherWith(
                                fadeOut(tween(160, easing = FastOutSlowInEasing)) +
                                    slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { if (targetState) -it / 6 else it / 6 },
                            )
                    },
                    label = "player_lyrics_switch",
                ) { showLyrics ->
                    if (showLyrics) LyricsPage(state, devices, vm, theme, Modifier.fillMaxSize(), verifyBetter)
                    else NowPlaying(state, vm, theme, Modifier.fillMaxSize())
                }
            }
        } else if (route.startsWith("library:")) {
            LibraryBrowser(vm, state, collection, openCollection, Modifier.weight(1f), libraryCategory,
                close = { if (collection != null) collectionTrail = collectionTrail.dropLast(1) else { library = false; if (tab == "音乐库") tab = "首页" } },
                signIn = { accountMenu = true },
                openDownloads = {
                    val fromLibrary = tab == DeskBackNavigation.TAB_LIBRARY
                    collectionTrail = emptyList()
                    library = false
                    tab = DeskBackNavigation.TAB_RECENT
                    downloads = true
                    downloadsReturnToLibrary = fromLibrary
                },
                onCategoryChange = { libraryCategory = it },
                backEnabled = !expanded && !theaterMode,
                columns = window.collectionColumns, compact = compactLandscape)
        } else if (route == "tab:explore") {
            ExploreBrowser(vm, exploreSection, { exploreSection = it }, play = { track, _ ->
                if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(track)
            }, open = openCollection, modifier = Modifier.weight(1f), compact = compactLandscape)
        } else {
            if (onHome) HomeSearchBar(
                query,
                edit = { query = it.take(160) },
                clear = ::resetSearch,
                suggest = vm::searchSuggestions,
                suggestRich = vm::searchSuggestionsRich,
                onPickTrack = { track ->
                    if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(track)
                },
                onPickCollection = openCollection,
                onFocusChanged = { searchFocused = it },
                clearFocusNonce = searchClearFocusNonce,
                autoFocusNonce = searchFocusNonce,
                compact = compactLandscape,
                history = appOptions.searchHistory,
                onRemoveHistory = vm::removeSearchHistory,
                onClearHistory = vm::clearSearchHistory,
                submit = { term ->
                    query = term
                    submittedQuery = term
                    searchSection = SearchSection.All
                    if (searchScope == "online") vm.search(term, searchSection)
                    else vm.recordSearchHistory(term)
                },
            )
            if (onHome) submittedQuery?.let { term ->
                LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = if (compactLandscape) 12.dp else 16.dp, vertical = if (compactLandscape) 2.dp else 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 8.dp),
                ) {
                    val scopeChipMod = if (compactLandscape) Modifier.height(28.dp) else Modifier.height(32.dp)
                    val scopeChipFs = if (compactLandscape) 11.sp else 12.sp
                    item("scope-online") {
                        FilterChip(
                            selected = searchScope == "online",
                            onClick = {
                                if (searchScope != "online") {
                                    searchScope = "online"
                                    vm.search(term, searchSection)
                                }
                            },
                            modifier = scopeChipMod,
                            label = { Text("YouTube Music", maxLines = 1, fontSize = scopeChipFs) },
                        )
                    }
                    item("scope-offline") {
                        FilterChip(
                            selected = searchScope == "offline",
                            onClick = { searchScope = "offline" },
                            modifier = scopeChipMod,
                            label = { Text("离线与本地", maxLines = 1, fontSize = scopeChipFs) },
                        )
                    }
                    item("scope-recent") {
                        FilterChip(
                            selected = searchScope == "recent",
                            onClick = { searchScope = "recent" },
                            modifier = scopeChipMod,
                            label = { Text("最近播放", maxLines = 1, fontSize = scopeChipFs) },
                        )
                    }
                }
                if (searchScope == "online") {
                    CatalogFilters(SearchSection.entries, searchSection, SearchSection::title, compact = compactLandscape) { selected ->
                        if (selected != searchSection) {
                            searchSection = selected
                            vm.search(term, selected)
                        }
                    }
                }
            }
            if (state.loading && (submittedQuery == null || searchScope == "online")) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp), color = Accent)
            state.error?.let { error ->
                if (onHome && error.startsWith("内容加载失败")) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { submittedQuery?.let { vm.search(it, searchSection) } ?: vm.home() }) { Text("重试") }
                    }
                } else Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp))
            }
            if (tab == "队列" && devices.connected != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("电脑待播清单 · ${devices.queue.size} 首", color = Muted, fontSize = 13.sp)
                    TextButton(onClick = vm::refreshRemoteQueue) { Text("刷新电脑队列") }
                }
            } else if (tab == "队列" && listenTogether.role == app.ytmdesk.android.connect.LtRole.GUEST && listenTogether.connected) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("房主待播清单 · ${listenTogether.queue.size} 首", color = Muted, fontSize = 13.sp)
                    TextButton(onClick = vm::ltRequestSync) { Text("重新同步") }
                }
            }
            if (tab == "最近") LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = if (compactLandscape) 12.dp else 20.dp, vertical = if (compactLandscape) 2.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 8.dp),
            ) {
                val recentChipMod = if (compactLandscape) Modifier.height(30.dp) else Modifier
                val recentChipFs = if (compactLandscape) 12.sp else 13.sp
                item { FilterChip(!downloads, onClick = { downloads = false; downloadsReturnToLibrary = false }, modifier = recentChipMod, label = { Text("本机记录", maxLines = 1, fontSize = recentChipFs) }) }
                item { FilterChip(downloads, onClick = { downloads = true; downloadsReturnToLibrary = false }, modifier = recentChipMod, label = { Text("离线音乐", maxLines = 1, fontSize = recentChipFs) }) }
                item { FilterChip(false, onClick = { libraryCategory = LibraryCategory.Local; library = true }, modifier = recentChipMod, label = { Text("本地音乐", maxLines = 1, fontSize = recentChipFs) }) }
                item { FilterChip(false, onClick = { libraryCategory = LibraryCategory.History; library = true }, modifier = recentChipMod, label = { Text("账号记录", maxLines = 1, fontSize = recentChipFs) }) }
            }
            if (tab == "最近" && downloads) state.offlineNotice?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = Muted) }
            if (tab == "最近" && downloads && state.downloads.size > 1) {
                TextButton(enabled = state.ready && devices.connected == null,
                    onClick = { vm.playShuffledCollection(state.downloads) }) { Text("随机播放全部下载") }
            }
            val rawShelves = if (onHome && submittedQuery == null) rawHomeShelves else emptyList()
            val homeShelves = if (onHome && submittedQuery == null) {
                orderedHomeShelves.filterNot { it.title in appOptions.hiddenHomeSections }
            } else emptyList()
            val homeCardWidth = if (compactLandscape) {
                when (appOptions.homeCardSize) {
                    "small" -> 96
                    "large" -> 124
                    else -> 108
                }
            } else {
                when (appOptions.homeCardSize) {
                    "small" -> 116
                    "large" -> 176
                    else -> 144
                }
            }
            if (onHome && submittedQuery == null) {
                val message = when {
                    homeFeed?.homeFromExplore == true -> "首页暂不可用，正在显示公开探索内容。"
                    homeFeed?.guestFallback == true -> "账号首页暂不可用，正在显示访客推荐。"
                    else -> null
                }
                if (message != null) Text(message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Muted)
            }
            val localScopedSearchTracks = remember(submittedQuery, searchScope, state.downloads, localTracks, state.recent) {
                val q = submittedQuery?.trim().orEmpty()
                if (q.isBlank() || searchScope == "online") emptyList()
                else {
                    val source = if (searchScope == "offline") (state.downloads + localTracks).distinctBy { it.id } else state.recent
                    source.filter { t ->
                        t.title.contains(q, ignoreCase = true) ||
                            t.artist.contains(q, ignoreCase = true)
                    }
                }
            }
            val tracks = when {
                tab == "队列" -> state.queue
                tab == "最近" -> if (downloads) state.downloads else state.recent
                onHome && submittedQuery != null && searchScope != "online" -> localScopedSearchTracks
                else -> if (state.loading || homeShelves.isNotEmpty()) emptyList() else state.tracks
            }
            val visibleCollections = if (onHome && !state.loading && homeShelves.isEmpty() && (submittedQuery == null || searchScope == "online")) collections else emptyList()
            val queueListState = rememberLazyListState()
            val listScope = rememberCoroutineScope()
            val jumpOptions by vm.preferences.state.collectAsStateWithLifecycle()
            LaunchedEffect(queueListState, onHome, submittedQuery, searchScope, searchMeta.continuation, searchMeta.loadingMore) {
                if (!onHome || submittedQuery == null || searchScope != "online" || searchMeta.continuation == null || searchMeta.loadingMore) return@LaunchedEffect
                snapshotFlow {
                    val info = queueListState.layoutInfo
                    val total = info.totalItemsCount
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    total > 0 && last >= total - 3
                }.collect { nearEnd ->
                    if (nearEnd) vm.loadMoreSearch()
                }
            }
            key(tab, submittedQuery, searchSection, searchScope) {
                Box(Modifier.weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = queueListState,
                    contentPadding = PaddingValues(
                        horizontal = if (compactLandscape) 12.dp else 16.dp,
                        vertical = if (compactLandscape) 6.dp else 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else if (onHome) 12.dp else 6.dp),
                ) {
                    if (onHome && submittedQuery == null && appOptions.pinnedShortcuts.isNotEmpty()) {
                        item("pinned-shortcuts") {
                            val allCols = remember(collections, rawShelves) {
                                (collections + rawShelves.flatMap { it.collections }).associateBy { it.id }
                            }
                            val allTracks = remember(state.recent, state.downloads, rawShelves) {
                                (state.recent + state.downloads + rawShelves.flatMap { it.tracks }).associateBy { it.id }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    BrowseSectionTitle("已置顶", compact = compactLandscape)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { editHomeOpen = true },
                                        modifier = if (compactLandscape) Modifier.height(28.dp) else Modifier,
                                        contentPadding = if (compactLandscape) PaddingValues(horizontal = 8.dp, vertical = 0.dp) else ButtonDefaults.TextButtonContentPadding,
                                    ) { Text("管理置顶", fontSize = 12.sp) }
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 10.dp)) {
                                    items(appOptions.pinnedShortcuts, key = { "pin:$it" }) { entry ->
                                        val parts = entry.split('|')
                                        val pinId = parts.getOrElse(0) { entry }
                                        val isTrackPin = pinId.startsWith("track:")
                                        val rawId = if (isTrackPin) pinId.removePrefix("track:") else pinId
                                        val pinTitle = parts.getOrElse(1) { "" }.ifBlank { rawId }
                                        val pinSub = parts.getOrElse(2) { "" }.ifBlank { if (isTrackPin) "歌曲" else "固定入口" }
                                        val pinArt = parts.getOrElse(3) { "" }
                                        val tileShape = RoundedCornerShape(if (compactLandscape) 11.dp else 14.dp)
                                        @OptIn(ExperimentalFoundationApi::class)
                                        Surface(
                                            shape = tileShape,
                                            color = colors.surface.copy(alpha = 0.85f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
                                            modifier = Modifier
                                                .width(if (compactLandscape) 152.dp else 172.dp)
                                                .clip(tileShape)
                                                .combinedClickable(
                                                    onClick = {
                                                        if (isTrackPin) {
                                                            val tr = allTracks[rawId] ?: Track(
                                                                id = rawId,
                                                                title = pinTitle,
                                                                artist = pinSub,
                                                                artwork = pinArt,
                                                            )
                                                            if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(tr)
                                                        } else {
                                                            val col = allCols[rawId] ?: MusicCollection(
                                                                id = rawId,
                                                                title = pinTitle,
                                                                subtitle = pinSub,
                                                                artwork = pinArt,
                                                            )
                                                            openCollection(col)
                                                        }
                                                    },
                                                    onLongClick = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        vm.togglePinShortcut(pinId, pinTitle, pinSub, pinArt)
                                                        android.widget.Toast.makeText(context, strings("已取消首页置顶"), android.widget.Toast.LENGTH_SHORT).show()
                                                    },
                                                ),
                                        ) {
                                            Row(
                                                Modifier.padding(if (compactLandscape) 6.dp else 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 10.dp),
                                            ) {
                                                Box(
                                                    Modifier.size(if (compactLandscape) 34.dp else 44.dp).clip(RoundedCornerShape(if (compactLandscape) 8.dp else 10.dp))
                                                        .background(colors.surfaceVariant),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (pinArt.startsWith("http")) {
                                                        AsyncImage(pinArt, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                                                    } else {
                                                        PlayerIcon(if (isTrackPin) Glyph.Play else Glyph.Library, null, Accent, if (compactLandscape) 17 else 20)
                                                    }
                                                }
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                    RawText(pinTitle, fontWeight = FontWeight.SemiBold, fontSize = if (compactLandscape) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    RawText(pinSub, color = Muted, fontSize = if (compactLandscape) 10.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                    item("pin-add-more") {
                                        Surface(
                                            onClick = { editHomeOpen = true },
                                            shape = RoundedCornerShape(if (compactLandscape) 11.dp else 14.dp),
                                            color = colors.surfaceVariant.copy(alpha = 0.55f),
                                            modifier = Modifier.height(if (compactLandscape) 46.dp else 60.dp),
                                        ) {
                                            Row(
                                                Modifier.padding(horizontal = if (compactLandscape) 10.dp else 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                PlayerIcon(Glyph.Follow, null, Accent, 16)
                                                Text("添加置顶", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (onHome && submittedQuery == null && rawShelves.isNotEmpty()) {
                        item("home-shortcuts-empty") {
                            Column(verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    BrowseSectionTitle("已置顶", compact = compactLandscape)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { editHomeOpen = true },
                                        modifier = if (compactLandscape) Modifier.height(28.dp) else Modifier,
                                        contentPadding = if (compactLandscape) PaddingValues(horizontal = 8.dp, vertical = 0.dp) else ButtonDefaults.TextButtonContentPadding,
                                    ) {
                                        val hiddenCnt = appOptions.hiddenHomeSections.size
                                        Text(if (hiddenCnt > 0) "管理分类 (已隐藏 $hiddenCnt)" else "管理首页分类", fontSize = 12.sp)
                                    }
                                }
                                Surface(
                                    onClick = { editHomeOpen = true },
                                    shape = RoundedCornerShape(if (compactLandscape) 12.dp else 16.dp),
                                    color = colors.surface.copy(alpha = 0.65f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(Modifier.padding(horizontal = if (compactLandscape) 10.dp else 14.dp, vertical = if (compactLandscape) 8.dp else 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(Modifier.size(if (compactLandscape) 32.dp else 40.dp).clip(RoundedCornerShape(10.dp))
                                            .background(colors.primary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center) {
                                            PlayerIcon(Glyph.Follow, null, colors.primary, if (compactLandscape) 16 else 20)
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text("新增置顶捷径", fontWeight = FontWeight.SemiBold, fontSize = if (compactLandscape) 13.sp else 14.sp)
                                            if (!compactLandscape) Text("将常听的歌曲、歌单或专辑置顶到首页，点击即可直达。", color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(homeShelves, key = { index, shelf -> "recommendation:$index:${shelf.title}" }) { _, shelf ->
                        HomeRecommendationShelf(shelf, play = { track, _ ->
                            if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(track)
                        }, open = openCollection, cardWidthDp = homeCardWidth, compact = compactLandscape)
                    }
                    if (onHome && submittedQuery != null && searchScope == "online" && !state.loading) {
                        searchMeta.didYouMean?.let { dym ->
                            item("search-did-you-mean") {
                                Surface(
                                    onClick = {
                                        query = dym
                                        submittedQuery = dym
                                        vm.search(dym, searchSection)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 12.dp, vertical = if (compactLandscape) 6.dp else 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text("你是不是要找：", color = Muted, fontSize = if (compactLandscape) 12.sp else 13.sp)
                                        RawText(dym, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = if (compactLandscape) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        searchMeta.topResult?.let { top ->
                            item("search-top-result") {
                                val isArtist = top.collection?.isArtist == true
                                val artSize = if (compactLandscape) 54.dp else 68.dp
                                Surface(
                                    onClick = {
                                        top.track?.let { t ->
                                            if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(t)
                                        } ?: top.collection?.let(openCollection)
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                                    modifier = Modifier.fillMaxWidth().border(1.dp, Accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp)),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(if (compactLandscape) 10.dp else 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier.size(artSize)
                                                .clip(if (isArtist) CircleShape else RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surface),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (top.artwork.isNotBlank()) {
                                                coil3.compose.AsyncImage(
                                                    model = top.artwork,
                                                    contentDescription = null,
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop,
                                                )
                                            } else {
                                                PlayerIcon(Glyph.Cover, null, Muted, 24)
                                            }
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Accent.copy(alpha = 0.18f),
                                            ) {
                                                Text(
                                                    "最佳结果",
                                                    fontSize = 10.sp,
                                                    color = Accent,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                            RawText(
                                                top.title,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = if (compactLandscape) 15.sp else 17.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (top.subtitle.isNotBlank()) {
                                                RawText(
                                                    top.subtitle,
                                                    color = Muted,
                                                    fontSize = if (compactLandscape) 12.sp else 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                top.track?.let { t ->
                                                    if (state.ready && (!devices.busy || devices.selectingTrack)) vm.playRelated(t)
                                                } ?: top.collection?.let(openCollection)
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                            modifier = Modifier.height(34.dp),
                                        ) { Text(if (top.track != null) "播放" else "打开", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                    if (visibleCollections.isNotEmpty()) item("collection-shelf") {
                        CollectionShelf(visibleCollections, if (submittedQuery == null) "专辑与歌单" else "匹配的内容", openCollection, cardWidthDp = homeCardWidth, compact = compactLandscape)
                    }
                    if (onHome && tracks.isNotEmpty()) item("songs-heading") {
                        BrowseSectionTitle(
                            when {
                                submittedQuery == null -> "推荐歌曲"
                                searchScope == "offline" -> "离线与本地匹配"
                                searchScope == "recent" -> "最近播放匹配"
                                else -> "匹配的歌曲"
                            },
                            compact = compactLandscape,
                        )
                    }
                    val isLtGuestQueue = tab == "队列" && devices.connected == null &&
                        listenTogether.role == app.ytmdesk.android.connect.LtRole.GUEST &&
                        listenTogether.connected && listenTogether.queue.isNotEmpty()
                    val queueOrTracksEmpty = when {
                        tab == "队列" && devices.connected != null -> devices.queue.isEmpty()
                        isLtGuestQueue -> false
                        else -> tracks.isEmpty()
                    }
                    if (queueOrTracksEmpty && !state.loading && homeShelves.isEmpty() && visibleCollections.isEmpty() && searchMeta.topResult == null && (!onHome || state.error == null || searchScope != "online")) item {
                        Column(Modifier.padding(16.dp)) {
                            Text(when {
                                tab == "队列" -> "还没有待播放的歌曲"
                                tab == "最近" && downloads -> "暂无离线音乐"
                                onHome && submittedQuery != null -> "没有找到匹配内容"
                                else -> "从一首喜欢的歌开始"
                            }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            if (tab == "最近" && downloads) Text("在播放页点下载图标保存歌曲。", color = Muted)
                            else if (onHome && submittedQuery == null) TextButton(onClick = { vm.home() }) { Text("刷新首页") }
                        }
                    }
                    if (tab == "队列" && devices.connected != null) {
                        items(devices.queue, key = { it.index }) { entry ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((entry.index + 1).toString(), Modifier.width(32.dp), color = Muted)
                                TrackRow(entry.track, entry.selected, !devices.busy || devices.selectingTrack) { vm.playRemoteQueue(entry) }
                            }
                        }
                    } else if (isLtGuestQueue) {
                        itemsIndexed(listenTogether.queue, key = { idx, t -> "lt:$idx:${t.id}" }) { idx, ltTrack ->
                            val track = Track(
                                ltTrack.id,
                                ltTrack.title.ifBlank { ltTrack.id },
                                ltTrack.artist,
                                ltTrack.thumbnail.ifBlank { "https://i.ytimg.com/vi/${ltTrack.id}/hqdefault.jpg" },
                            )
                            val isCurrent = listenTogether.currentTrack?.id == ltTrack.id || state.current?.id == ltTrack.id
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((idx + 1).toString(), Modifier.width(32.dp), color = Muted)
                                TrackRow(track, isCurrent, enabled = false) {}
                            }
                        }
                    } else itemsIndexed(tracks, key = { idx, t -> if (tab == "队列") "q:$idx:${t.id}" else t.id }) { idx, track ->
                        if (tab == "最近" && downloads) {
                            var menu by remember { mutableStateOf(false) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { TrackRow(track, state.current?.id == track.id, state.ready && devices.connected == null) { vm.play(track, tracks) } }
                                Box {
                                    PlayerButton(Glyph.More, "离线歌曲选项", Muted) { menu = true }
                                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text("移除下载") }, enabled = state.queue.none { it.id == track.id } || devices.connected != null,
                                            onClick = { menu = false; vm.removeDownload(track) })
                                    }
                                }
                            }
                        } else TrackRow(track, state.current?.id == track.id,
                            state.ready && (!devices.busy || devices.selectingTrack),
                            queueIndex = idx.takeIf { tab == "队列" }) {
                            if (tab == "队列") vm.jumpToQueueTrack(track) else vm.playRelated(track)
                        }
                    }
                    if (onHome && submittedQuery != null && searchScope == "online" && searchMeta.continuation != null) item("search-continuation") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = vm::loadMoreSearch, enabled = !searchMeta.loadingMore) {
                                Text(if (searchMeta.loadingMore) "正在加载更多…" else "加载更多结果")
                            }
                        }
                    }
                    if (onHome && submittedQuery == null && homeFeed?.continuation != null) item("home-continuation") {
                        TextButton(onClick = vm::loadMoreHome, enabled = !state.loading) { Text("加载更多推荐") }
                    }
                }
                if (tab == "队列" && devices.connected == null && jumpOptions.jumpToPlaying && state.index in state.queue.indices) {
                    Button(
                        onClick = { listScope.launch { queueListState.animateScrollToItem(state.index) } },
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) { Text("回到当前", fontSize = 12.sp) }
                }
                }
            }
        }
        }
        }
        var lastMiniTrack by remember { mutableStateOf<Track?>(null) }
        state.current?.let { lastMiniTrack = it }
        AnimatedVisibility(
            visible = tab != "设备" && !expanded && state.current != null,
            enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                slideInVertically(spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)) { it / 2 } +
                scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.96f),
            exit = fadeOut(tween(150, easing = FastOutSlowInEasing)) +
                slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 },
        ) {
            lastMiniTrack?.let { track ->
                val shape = RoundedCornerShape(16.dp)
                val targetProgress = if (state.duration > 0L) (state.position.toFloat() / state.duration.toFloat()).coerceIn(0f, 1f) else 0f
                val animatedProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "mini_progress",
                )
                var miniDragX by remember { mutableFloatStateOf(0f) }
                @OptIn(ExperimentalFoundationApi::class)
                Column(Modifier.padding(horizontal = 10.dp).clip(shape)
                    .graphicsLayer { translationX = miniDragX * 0.35f }
                    .background(Brush.horizontalGradient(listOf(colors.surfaceVariant, colors.surface)))
                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.25f), shape)
                    .pointerInput(track.id, devices.busy) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (!devices.busy) {
                                    if (miniDragX < -90f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.next()
                                    } else if (miniDragX > 90f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.previous()
                                    }
                                }
                                miniDragX = 0f
                            },
                            onDragCancel = { miniDragX = 0f },
                        ) { _, dragAmount ->
                            miniDragX = (miniDragX + dragAmount).coerceIn(-160f, 160f)
                        }
                    }
                    .combinedClickable(
                        onClick = { expanded = true },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            ctxController.openTrack(track, state.index.takeIf { it >= 0 && !devices.connected.let { c -> c != null } })
                        },
                    )) {
                    Row(
                        Modifier.padding(
                            horizontal = if (compactLandscape) 10.dp else 12.dp,
                            vertical = if (compactLandscape) 4.dp else 8.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(track, Modifier.size(if (compactLandscape) 34.dp else 44.dp), corner = if (compactLandscape) 8 else 10)
                        Column(Modifier.weight(1f).padding(horizontal = if (compactLandscape) 10.dp else 12.dp)) {
                            RawText(
                                track.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = if (compactLandscape) 13.sp else 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                            RawText(
                                state.playbackMessage?.let(strings::invoke) ?: track.artist,
                                color = Muted,
                                fontSize = if (compactLandscape) 11.sp else 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PlayerButton(if (state.playing) Glyph.Pause else Glyph.Play, if (state.playing) "暂停" else "播放", Ink, !devices.busy, onClick = vm::toggle)
                    }
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Accent,
                        trackColor = colors.outlineVariant.copy(alpha = 0.2f),
                    )
                }
            }
        }
        if (!expanded && !window.sideNavigation) {
            DeskNavigation(tab, ::selectTab, vertical = false, modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 720.dp).fillMaxWidth())
        }
    }
    }
    }
    }
    }
    if (theaterMode && state.current != null) {
        TheaterModeOverlay(
            state = state,
            devices = devices,
            vm = vm,
            theme = theme,
            onClose = { theaterMode = false },
        )
    }
    availableUpdate?.let { info ->
        val uriHandler = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { if (!autoUpdateInstalling) availableUpdate = null },
            title = {
                RawText(
                    strings("发现新版本") + " ${info.versionTag}" + if (info.isPrerelease) " (Preview)" else "",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RawText("v${autoUpdater.currentVersion()} → ${info.versionTag}", fontSize = 12.sp, color = Accent)
                    RawText(info.changelog.ifBlank { strings("包含新功能与问题修复。") }, fontSize = 13.sp)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !autoUpdateInstalling,
                        onClick = {
                            autoUpdater.skipVersion(info.versionTag)
                            availableUpdate = null
                        },
                    ) { Text("跳过此版本") }
                    TextButton(
                        enabled = !autoUpdateInstalling,
                        onClick = { availableUpdate = null },
                    ) { Text("稍后") }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !autoUpdateInstalling,
                    onClick = {
                        val apk = info.apkDownloadUrl
                        if (apk != null) {
                            autoUpdateInstalling = true
                            autoUpdateScope.launch {
                                runCatching { autoUpdater.downloadAndInstall(apk) }
                                    .onFailure {
                                        android.widget.Toast.makeText(context, it.message ?: strings("下载失败"), android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                autoUpdateInstalling = false
                                availableUpdate = null
                            }
                        } else {
                            runCatching { uriHandler.openUri(info.htmlUrl) }
                            availableUpdate = null
                        }
                    },
                ) { Text(if (autoUpdateInstalling) "正在下载 APK…" else if (info.apkDownloadUrl != null) "下载并安装" else "打开发布页") }
            },
        )
    }
    if (showListenTogether) {
        val profile by vm.accountProfile.collectAsStateWithLifecycle()
        ListenTogetherModal(
            state = listenTogether,
            defaultNickname = profile.name,
            canSuggestCurrent = state.current?.id?.matches(Regex("[A-Za-z0-9_-]{11}")) == true && devices.connected == null,
            onCreateRoom = vm::ltCreateRoom,
            onJoinRoom = vm::ltJoinRoom,
            onLeaveRoom = vm::ltLeaveRoom,
            onApproveJoin = vm::ltApproveJoin,
            onRejectJoin = vm::ltRejectJoin,
            onKickUser = vm::ltKickUser,
            onTransferHost = vm::ltTransferHost,
            onSuggestCurrent = vm::ltSuggestCurrent,
            onApproveSuggestion = vm::ltApproveSuggestion,
            onRejectSuggestion = vm::ltRejectSuggestion,
            onRequestSync = vm::ltRequestSync,
            onSetAutoApprove = vm::ltSetAutoApprove,
            onSetSyncVolume = vm::ltSetSyncVolume,
            onDismiss = { showListenTogether = false },
        )
    }
    if (settings) DeskSettingsPage(vm, theme, setTheme, devices.connected != null, language, selectLanguage, verifyBetter, close = { settings = false },
        openAccount = { settings = false; accountMenu = true }, authorizeDiscord = authorizeDiscord,
        exportDiagnostics = ::exportDiagnostics, exportingDiagnostics = exportingDiagnostics,
        shareDiagnostics = ::shareDiagnostics,
        uploadDiagnostics = ::uploadDiagnostics, uploadingDiagnostics = uploadingDiagnostics)
    if (uploadedUrl != null) AlertDialog(
        onDismissRequest = { uploadedUrl = null },
        title = { Text("诊断日志已上传") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("在线链接已自动复制到剪贴板：", fontSize = 14.sp)
                Text(uploadedUrl.orEmpty(), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("链接公开可读（7天有效），不含任何账号与隐私信息。", color = Muted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uploadedUrl)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                runCatching { context.startActivity(intent) }
            }) { Text("在浏览器打开") }
        },
        dismissButton = {
            TextButton(onClick = { uploadedUrl = null }) { Text("完成") }
        }
    )
    if (editHomeOpen) {
        val currentTitles = remember(orderedHomeShelves) { orderedHomeShelves.map { it.title } }
        AlertDialog(
            onDismissRequest = { editHomeOpen = false },
            title = { Text("自定义首页布局") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("卡片尺寸", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("small" to "紧凑", "medium" to "标准", "large" to "大卡片").forEach { (id, label) ->
                            FilterChip(
                                selected = appOptions.homeCardSize == id,
                                onClick = { vm.preferences.update { it.copy(homeCardSize = id) } },
                                label = { Text(label) },
                            )
                        }
                    }
                    val allManagedTitles = remember(currentTitles, appOptions.hiddenHomeSections) {
                        currentTitles + appOptions.hiddenHomeSections.filterNot { it in currentTitles }
                    }
                    if (allManagedTitles.isNotEmpty()) {
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("首页分类显示与排序", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (appOptions.hiddenHomeSections.isNotEmpty()) {
                                TextButton(
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    onClick = { vm.preferences.update { it.copy(hiddenHomeSections = emptySet()) } },
                                ) { Text("全部显示", fontSize = 12.sp) }
                            }
                        }
                        allManagedTitles.forEach { title ->
                            val visible = title !in appOptions.hiddenHomeSections
                            val idx = currentTitles.indexOf(title)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = visible,
                                    onCheckedChange = { checked ->
                                        vm.preferences.update { opts ->
                                            val next = if (checked) opts.hiddenHomeSections - title else opts.hiddenHomeSections + title
                                            opts.copy(hiddenHomeSections = next)
                                        }
                                    },
                                )
                                RawText(
                                    title,
                                    Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp,
                                    color = if (visible) MaterialTheme.colorScheme.onSurface else Muted,
                                )
                                if (visible && idx >= 0 && currentTitles.size > 1) {
                                    if (idx > 0) {
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                            onClick = {
                                                val list = currentTitles.toMutableList()
                                                list.add(0, list.removeAt(idx))
                                                vm.preferences.update { it.copy(homeSectionOrder = list.joinToString("\n")) }
                                            },
                                        ) { Text("置顶", fontSize = 11.sp) }
                                    }
                                    TextButton(
                                        enabled = idx > 0,
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                                        onClick = {
                                            val list = currentTitles.toMutableList()
                                            list.add(idx - 1, list.removeAt(idx))
                                            vm.preferences.update { it.copy(homeSectionOrder = list.joinToString("\n")) }
                                        },
                                    ) { Text("↑") }
                                    TextButton(
                                        enabled = idx < currentTitles.lastIndex,
                                        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
                                        onClick = {
                                            val list = currentTitles.toMutableList()
                                            list.add(idx + 1, list.removeAt(idx))
                                            vm.preferences.update { it.copy(homeSectionOrder = list.joinToString("\n")) }
                                        },
                                    ) { Text("↓") }
                                }
                            }
                        }
                    }
                    if (appOptions.pinnedShortcuts.isNotEmpty()) {
                        HorizontalDivider()
                        RawText("${strings("已置顶捷径")} (${appOptions.pinnedShortcuts.size})", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        appOptions.pinnedShortcuts.forEach { entry ->
                            val parts = entry.split('|')
                            val pinId = parts.getOrElse(0) { entry }
                            val pinTitle = parts.getOrElse(1) { "" }.ifBlank { pinId.removePrefix("track:") }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                RawText(pinTitle, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { vm.togglePinShortcut(pinId, pinTitle, "", "") }) { Text("取消置顶", fontSize = 12.sp) }
                            }
                        }
                    }
                    val pinCandidates = remember(collections, orderedHomeShelves, state.recent, state.downloads) {
                        val list = mutableListOf<Array<String>>()
                        val seen = hashSetOf<String>()
                        fun addItem(id: String, title: String, sub: String, art: String) {
                            if (id.isNotBlank() && title.isNotBlank() && seen.add(id)) list.add(arrayOf(id, title, sub, art))
                        }
                        addItem("VLLM", strings("喜欢的歌曲"), strings("自动播放列表"), "")
                        (collections + orderedHomeShelves.flatMap { it.collections }).take(10).forEach { col ->
                            addItem(col.id, col.title, col.subtitle.ifBlank { col.category }, col.artwork)
                        }
                        (state.recent + state.downloads).take(10).forEach { tr ->
                            addItem("track:${tr.id}", tr.title, tr.artist, tr.artwork)
                        }
                        list
                    }
                    if (pinCandidates.isNotEmpty()) {
                        HorizontalDivider()
                        Text("快速选择要置顶的内容", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        pinCandidates.forEach { cand ->
                            val cid = cand[0]
                            val cTitle = cand[1]
                            val cSub = cand[2]
                            val cArt = cand[3]
                            val isPinned = appOptions.pinnedShortcuts.any { it.startsWith("$cid|") }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    RawText(cTitle, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (cSub.isNotBlank()) RawText(cSub, fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { vm.togglePinShortcut(cid, cTitle, cSub, cArt) }) {
                                    Text(if (isPinned) "已置顶" else "置顶", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editHomeOpen = false }) { Text("完成") } },
        )
    }
    var confirmLogout by remember { mutableStateOf(false) }
    fun launchLogin(fresh: Boolean) {
        if (state.isOffline) {
            android.widget.Toast.makeText(context, strings("当前处于离线模式，请联网后再登录"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (fresh) vm.prepareForFreshLogin()
        context.startActivity(Intent(context, LoginActivity::class.java).putExtra(LoginActivity.EXTRA_FRESH_LOGIN, fresh))
    }
    if (accountMenu) {
        val profile by vm.accountProfile.collectAsStateWithLifecycle()
        val accounts by vm.savedAccounts.collectAsStateWithLifecycle()
        val activeAccountId by vm.activeAccountId.collectAsStateWithLifecycle()
        val signedIn by vm.signedInState.collectAsStateWithLifecycle()
        AlertDialog(onDismissRequest = { accountMenu = false }, title = { Text("YouTube Music 账号与多账号切换") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (signedIn && (profile.name.isNotBlank() || profile.avatar.startsWith("https://"))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 4.dp)) {
                    if (profile.avatar.startsWith("https://")) {
                        AsyncImage(profile.avatar, contentDescription = null,
                            modifier = Modifier.size(40.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    }
                    Column {
                        if (profile.name.isNotBlank()) RawText(profile.name, fontWeight = FontWeight.Bold)
                        if (profile.handle.isNotBlank()) RawText(profile.handle, color = Muted, fontSize = 12.sp)
                    }
                }
            } else if (!signedIn) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("未登录账号", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("登录 YouTube Music 同步歌单与赞过的音乐", fontSize = 12.sp, color = Muted)
                    }
                }
            }
            if (accounts.isNotEmpty()) {
                HorizontalDivider()
                Text("已保存账号 (${accounts.size}) · 点击切换", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                accounts.forEach { slot ->
                    val isCurrent = slot.id == activeAccountId
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (isCurrent) colors.primaryContainer else Color.Transparent)
                            .clickable(enabled = !isCurrent) {
                                vm.switchAccount(slot.id)
                                accountMenu = false
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            RawText(slot.name.ifBlank { strings("账号 ${slot.id.take(6)}") }, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium, fontSize = 13.sp)
                            if (slot.handle.isNotBlank()) RawText(slot.handle, color = Muted, fontSize = 11.sp)
                        }
                        if (isCurrent) Text("当前", color = colors.primary, fontSize = 12.sp, modifier = Modifier.padding(end = 6.dp))
                        TextButton(onClick = { vm.removeAccount(slot.id) }) { Text("删除", fontSize = 12.sp) }
                    }
                }
            }
            if (signedIn) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { accountMenu = false; launchLogin(fresh = true) },
                        modifier = Modifier.weight(1f),
                    ) { Text("切换账号", fontSize = 12.sp) }
                    TextButton(
                        onClick = { accountMenu = false; confirmLogout = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("退出登录", fontSize = 12.sp, color = colors.error) }
                }
            }
            HorizontalDivider()
            Text("登录会话加密保存在此应用内，与旧版和电脑端分开。", fontSize = 12.sp, color = Muted)
            TextButton(onClick = {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("YTM Desk diagnostics", app.ytmdesk.android.core.Diagnostics.snapshot()))
                android.widget.Toast.makeText(context, strings("诊断信息已复制"), android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("复制诊断信息") }
            TextButton(onClick = ::shareDiagnostics) { Text("分享诊断日志") }
            TextButton(onClick = ::uploadDiagnostics, enabled = !uploadingDiagnostics) {
                Text(if (uploadingDiagnostics) "正在上传..." else "上传生成在线链接")
            }
            TextButton(onClick = ::exportDiagnostics, enabled = !exportingDiagnostics) { Text("导出诊断日志") }
        } },
        confirmButton = { TextButton(onClick = { accountMenu = false; launchLogin(fresh = !signedIn) }) { Text(if (signedIn) "添加账号" else "登录 YouTube Music") } },
        dismissButton = { TextButton(onClick = { accountMenu = false }) { Text("关闭") } })
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("确认退出登录？") },
            text = { Text("退出登录后，已下载的离线歌曲、主题、均衡器和本地设置都会保留，不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    vm.logout()
                }) { Text("退出登录", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
    DeskContextMenuSheet(
        target = contextTarget,
        state = state,
        vm = vm,
        onShowSimilar = { contextSimilarTrack = it },
        onShowComments = { contextCommentsTrack = it },
        onShowLyricsManager = { contextLyricsTrack = it },
        onOpenArtist = { artist, vid -> ctxController.openArtist(artist, vid) },
        onDismiss = { contextTarget = null },
    )
    contextSimilarTrack?.let { tr -> SimilarTracksDialog(tr, vm) { contextSimilarTrack = null } }
    contextCommentsTrack?.let { tr -> TrackCommentsDialog(tr, vm) { contextCommentsTrack = null } }
    contextLyricsTrack?.let { tr -> ManualLyricDialog(tr, vm) { contextLyricsTrack = null } }
    }
}

@Composable
private fun DeskNavigation(
    active: String,
    choose: (String) -> Unit,
    vertical: Boolean,
    modifier: Modifier,
    compactRail: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val items = listOf("首页" to Glyph.Home, "探索" to Glyph.Search, "音乐库" to Glyph.Library, "最近" to Glyph.History,
        "队列" to Glyph.Queue, "设备" to Glyph.Device)
    val isGlassNav = colors.surface.alpha < 0.7f
    val frame = RoundedCornerShape(if (isGlassNav) 26.dp else 17.dp)
    val glassBorder = if (isGlassNav) Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.58f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.36f))
    ) else null
    if (vertical) {
        Column(
            modifier.padding(horizontal = if (compactRail) 6.dp else 10.dp, vertical = if (compactRail) 6.dp else 8.dp)
                .clip(frame)
                .background(if (isGlassNav) colors.surface else colors.surface.copy(alpha = .8f))
                .then(if (glassBorder != null) Modifier.border(1.dp, glassBorder, frame) else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(if (compactRail) 4.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(if (compactRail) 2.dp else 3.dp),
            horizontalAlignment = if (compactRail) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            items.forEach { (label, icon) ->
                val selected = active == label
                val color by animateColorAsState(if (selected) Accent else Muted, tween(200), label = "nav_v_color")
                val bg by animateColorAsState(if (selected) colors.secondaryContainer else Color.Transparent, tween(220), label = "nav_v_bg")
                val iconScale by animateFloatAsState(
                    if (selected) 1.08f else 1f,
                    spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                    label = "nav_v_scale",
                )
                if (compactRail) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .selectable(selected, role = Role.Tab, onClick = { choose(label) })
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                            PlayerIcon(icon, null, color, 18)
                        }
                        Text(label, color = color, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .selectable(selected, role = Role.Tab, onClick = { choose(label) })
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                            PlayerIcon(icon, null, color, 20)
                        }
                        Text(label, color = color, fontSize = 14.sp)
                    }
                }
            }
        }
    } else {
        Row(
            modifier.padding(horizontal = 10.dp, vertical = 5.dp).clip(frame)
                .background(if (isGlassNav) colors.surface else colors.surface.copy(alpha = .80f))
                .then(if (glassBorder != null) Modifier.border(1.dp, glassBorder, frame) else Modifier),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.forEach { (label, icon) ->
                val selected = active == label
                val color by animateColorAsState(if (selected) Accent else Muted, tween(200), label = "nav_h_color")
                val pillBg by animateColorAsState(if (selected) colors.secondaryContainer else Color.Transparent, tween(220), label = "nav_h_bg")
                val pillWidth by animateDpAsState(
                    if (selected) 46.dp else 32.dp,
                    spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                    label = "nav_h_pill_w",
                )
                val iconScale by animateFloatAsState(
                    if (selected) 1.09f else 1f,
                    spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
                    label = "nav_h_scale",
                )
                TextButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp),
                    onClick = { choose(label) }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.size(width = pillWidth, height = 27.dp)
                            .background(pillBg, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                                PlayerIcon(icon, null, color, 19)
                            }
                        }
                        Text(label, color = color, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeskSettingsPage(vm: DeskViewModel, theme: DeskTheme, setTheme: (DeskTheme) -> Unit,
    remote: Boolean, language: DeskLanguage, selectLanguage: (DeskLanguage) -> Unit, verifyBetter: () -> Unit,
    close: () -> Unit, openAccount: () -> Unit, authorizeDiscord: () -> Unit,
    exportDiagnostics: () -> Unit, exportingDiagnostics: Boolean,
    shareDiagnostics: () -> Unit,
    uploadDiagnostics: () -> Unit, uploadingDiagnostics: Boolean) {
    var section by rememberSaveable { mutableStateOf("") }
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    var showEqualizer by remember { mutableStateOf(false) }
    var showEffects by remember { mutableStateOf(false) }
    var showOrder by remember { mutableStateOf(false) }
    var showLibrary by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    if (showLibrary) {
        LyricLibraryPanel(vm) { showLibrary = false }
        return
    }
    if (showEqualizer) {
        EqualizerPanel(vm.equalizer, remote) { showEqualizer = false }
        return
    }
    if (showOrder) {
        LyricSourceOrderDialog(vm) { showOrder = false }
        return
    }
    val eq by vm.equalizer.state.collectAsStateWithLifecycle()
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    val disabled by vm.disabledLyricSources.collectAsStateWithLifecycle()
    val order by vm.lyricSourceOrder.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val update = vm.preferences::update
    fun handleSettingsBack() {
        when (DeskBackNavigation.resolveSettingsBack(section, settingsQuery)) {
            DeskBackNavigation.SettingsBackAction.PopSection -> section = ""
            DeskBackNavigation.SettingsBackAction.ClearQuery -> settingsQuery = ""
            DeskBackNavigation.SettingsBackAction.CloseSettings -> close()
        }
    }
    Dialog(onDismissRequest = ::handleSettingsBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            val compactSet = maxWidth > maxHeight && maxHeight < 480.dp
            Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compactSet) 2.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerButton(Glyph.Back, if (section.isNotEmpty()) "返回设置" else "关闭设置", Ink, onClick = ::handleSettingsBack)
                    AnimatedContent(
                        targetState = section,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            val entering = targetState.isNotEmpty()
                            (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                                slideInVertically(tween(200, easing = FastOutSlowInEasing)) { if (entering) 12 else -12 })
                                .togetherWith(
                                    fadeOut(tween(130, easing = FastOutSlowInEasing)) +
                                        slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { if (entering) -10 else 10 },
                                )
                        },
                        label = "settings_title_transition",
                    ) { titleSection ->
                        Text(
                            if (titleSection.isEmpty()) "设置" else if (titleSection == "播放") "播放设置" else titleSection,
                            style = if (compactSet) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    var languageMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { languageMenu = true }) {
                            Text("界面语言")
                            Spacer(Modifier.width(8.dp))
                            RawText(language.label)
                        }
                        DropdownMenu(languageMenu, onDismissRequest = { languageMenu = false }) {
                            DeskLanguage.entries.forEach { option ->
                                DropdownMenuItem(text = { RawText(option.label) }, onClick = {
                                    languageMenu = false
                                    selectLanguage(option)
                                })
                            }
                        }
                    }
                }
                AnimatedContent(
                    targetState = section,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val pushing = targetState.isNotEmpty() && initialState.isEmpty()
                        val popping = targetState.isEmpty() && initialState.isNotEmpty()
                        when {
                            pushing -> (
                                fadeIn(tween(230, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)) { it / 3 }
                                ).togetherWith(
                                    fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                                        slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { -it / 8 },
                                )
                            popping -> (
                                fadeIn(tween(230, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)) { -it / 6 }
                                ).togetherWith(
                                    fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                                        slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { it / 3 },
                                )
                            else -> (
                                fadeIn(tween(200, easing = FastOutSlowInEasing))
                                ).togetherWith(fadeOut(tween(140, easing = FastOutSlowInEasing)))
                        }
                    },
                    label = "settings_section_transition",
                ) { activeSection ->
                if (activeSection.isEmpty()) {
                    Column(Modifier.fillMaxSize()) {
                    val profile by vm.accountProfile.collectAsStateWithLifecycle()
                    Surface(
                        onClick = openAccount,
                        shape = RoundedCornerShape(20.dp),
                        color = Panel.copy(alpha = 0.85f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center) {
                                if (profile.avatar.startsWith("https://")) {
                                    AsyncImage(profile.avatar, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                                } else {
                                    PlayerIcon(Glyph.Group, null, Accent, 22)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                RawText(profile.name.ifBlank { strings("账号") }, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (vm.librarySignedIn) "已连接 YouTube Music" else "登录以同步歌单与推荐", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            PlayerIcon(Glyph.Next, null, Muted, 18)
                        }
                    }
                    OutlinedTextField(
                        value = settingsQuery,
                        onValueChange = { settingsQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(18.dp),
                        placeholder = { Text("搜索设置项（代理、悬浮窗、圆角、Discord、统计…）") },
                        singleLine = true,
                        trailingIcon = {
                            if (settingsQuery.isNotEmpty()) {
                                TextButton(onClick = { settingsQuery = "" }) { Text("清空") }
                            }
                        },
                    )
                    val searchMatches = remember(settingsQuery) {
                        val q = settingsQuery.trim()
                        if (q.isEmpty()) emptyList()
                        else listOf(
                            Triple("常规", "界面语言 / HTTP / HTTPS / SOCKS5 网络代理", "语言与代理"),
                            Triple("外观", "主题画廊 / 明暗模式 / 强调色 / 封面取色 / 界面圆角 / 动态背景 / 时钟", "主题与外观"),
                            Triple("播放", "定时播放 / 手机音量 / 触觉 / 广告拦截 / 均衡器 / 音效 / 艺人屏蔽", "播放与音效"),
                            Triple("歌词", "歌词翻译语言 / Better Lyrics / 歌词库 / 字号 / 罗马音 / AI 翻译 / 悬浮窗", "歌词与悬浮窗"),
                            Triple("集成与同步", "Discord 状态 / Rich Presence / Last.fm / ListenBrainz", "第三方集成"),
                            Triple("设备", "手机与电脑互联配对 / 6位验证码 / 共同收听", "设备互联"),
                            Triple("数据与存储", "存储分布 / 缓存清理 / 离线音频 / 备份与恢复 / 个人听歌统计", "数据与备份"),
                            Triple("关于", "应用版本 / 检查更新 / Beta / 诊断日志", "版本与日志"),
                        ).filter { (tabName, keywords, label) ->
                            keywords.contains(q, ignoreCase = true) || label.contains(q, ignoreCase = true) || tabName.contains(q, ignoreCase = true)
                        }
                    }
                    if (searchMatches.isNotEmpty()) {
                        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            searchMatches.forEach { (targetTab, _, label) ->
                                AssistChip(onClick = { section = targetTab; settingsQuery = "" }, label = { RawText("${strings(targetTab)} · ${strings(label)}") })
                            }
                        }
                    } else if (settingsQuery.isNotBlank()) {
                        Text("未找到匹配的设置分组，请换个关键词试试。", Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = Muted, fontSize = 12.sp)
                    }
                    val categories = listOf(
                        Triple("常规", Glyph.Settings, "语言、网络代理"),
                        Triple("外观", Glyph.Cover, "主题、配色、圆角与动态背景"),
                        Triple("播放", Glyph.Play, "音质、定时、均衡器、触觉与淡入淡出"),
                        Triple("歌词", Glyph.Lyrics, "歌词源、样式、罗马音与悬浮歌词"),
                        Triple("集成与同步", Glyph.Source, "Discord、Last.fm、ListenBrainz"),
                        Triple("设备", Glyph.Device, "手机与电脑互联配对、共同收听"),
                        Triple("数据与存储", Glyph.Download, "缓存分布、离线下载、备份与统计"),
                        Triple("关于", Glyph.More, "版本信息、检查更新与诊断日志"),
                    )
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = Panel.copy(alpha = 0.88f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
                        ) {
                            Column {
                                categories.forEachIndexed { idx, (keyId, icon, sub) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth()
                                            .clickable { section = keyId }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        Box(
                                            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            PlayerIcon(icon, null, Ink, 19)
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(keyId, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        PlayerIcon(Glyph.Next, null, Muted, 16)
                                    }
                                    if (idx < categories.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                } else {
                key(activeSection) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (activeSection) {
                            "播放" -> {
                                val state by vm.state.collectAsStateWithLifecycle()
                                SettingsGroup("定时播放") {
                                    ScheduledPlaybackSettings((context.applicationContext as DeskApplication).scheduledPlayback,
                                        state.current.takeUnless { remote }, language)
                                }
                                var volume by remember { mutableStateOf<Float?>(null) }
                                val shown = volume ?: options.phoneVolume
                                SettingsGroup("手机音量") {
                                    Text("${(shown * 100).toInt()}%", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                                    DeskSlider(shown, { volume = it }, onValueChangeFinished = { volume?.let(vm::phoneVolume); volume = null })
                                    Text(if (remote) "切回手机播放后生效。" else "下次开启应用时会沿用这个音量。", color = Muted, fontSize = 13.sp)
                                }
                                SettingsGroup("触觉") {
                                    val haptics = vm.musicHaptics
                                    val status by haptics.status.collectAsStateWithLifecycle()
                                    val offlineTimeline by haptics.offlineTimelineActive.collectAsStateWithLifecycle()
                                    SettingsSwitch("随音乐震动 · 实验性", options.musicHaptics, enabled = haptics.supported) { value ->
                                        update { it.copy(musicHaptics = value) }
                                    }
                                    val description = when {
                                        !haptics.supported -> "此设备不支持随音乐震动。"
                                        remote -> "切回手机播放后生效。"
                                        !options.musicHaptics -> "开启后，手机会根据本机播放的音乐产生震动。"
                                        offlineTimeline && status != app.ytmdesk.android.playback.MusicHaptics.Status.Failed -> "已使用离线歌曲的震动时间轴。"
                                        haptics.useRichTap && status == app.ytmdesk.android.playback.MusicHaptics.Status.Enabled -> "MiHaptic 正在跟随鼓点、轻拍和低频律动。"
                                        haptics.useVibrator && status == app.ytmdesk.android.playback.MusicHaptics.Status.Enabled -> "已启用通用节拍震动，正在跟随鼓点与低频律动。"
                                        status == app.ytmdesk.android.playback.MusicHaptics.Status.Enabled -> "系统已启用音乐触觉。"
                                        status == app.ytmdesk.android.playback.MusicHaptics.Status.Failed -> "系统未能启用音乐触觉，可重新开启开关再试。"
                                        haptics.useRichTap -> "MiHaptic 已就绪，等待本机音乐中的节拍。"
                                        haptics.useVibrator -> "通用节拍震动已就绪，等待本机音乐中的节拍。"
                                        else -> "等待手机开始播放。"
                                    }
                                    Text(description, color = Muted, fontSize = 13.sp)
                                    if (haptics.useBeatEngine) {
                                        SettingsSwitch("离线歌曲预分析", options.offlineHapticTimeline, enabled = options.musicHaptics) { value ->
                                            update { it.copy(offlineHapticTimeline = value) }
                                        }
                                        var strength by remember { mutableStateOf<Float?>(null) }
                                        val shownStrength = ((strength ?: options.hapticStrength.toFloat()) / 5f + .5f).toInt() * 5
                                        Text("震动强度 · $shownStrength%")
                                        DeskSlider(strength ?: options.hapticStrength.toFloat(), { strength = it }, valueRange = 40f..160f,
                                            onValueChangeFinished = {
                                                strength?.let { value -> update { it.copy(hapticStrength = ((value / 5f + .5f).toInt() * 5).coerceIn(40, 160)) } }
                                                strength = null
                                            })
                                    }
                                }
                                SettingsGroup("广告与片段") {
                                    SettingsSwitch("广告拦截 · 实验性", options.musicAdFilter) { value ->
                                        update { it.copy(musicAdFilter = value) }
                                    }
                                    Text(if (remote) "遥控电脑时使用电脑的广告拦截设置。"
                                        else "拦截已识别的 YouTube 广告请求。部分插播广告可能仍会出现。",
                                        color = Muted, fontSize = 13.sp)
                                }
                                SettingsGroup("离线下载") {
                                    SettingsSwitch("离线模式", options.offlineMode) { value ->
                                        vm.setManualOfflineMode(value)
                                    }
                                    Text("开启后不再请求网络，仅播放已下载的离线歌曲和本机音频。",
                                        color = Muted, fontSize = 13.sp)
                                    SettingsSwitch("智能下载", options.smartDownloads, change = vm::setSmartDownloads)
                                    Text("在不计流量的网络上，根据最近播放自动下载。每次最多 8 首，最多保留 ${SmartDownloads.MAX_TRACKS} 首自动下载歌曲。",
                                        color = Muted, fontSize = 13.sp)
                                    SettingsSwitch("仅在 Wi-Fi 下执行离线下载", options.wifiOnlyDownloads) { value ->
                                        update { it.copy(wifiOnlyDownloads = value) }
                                    }
                                    SettingsSwitch("自动同步下载「喜欢的音乐」", options.autoDownloadLiked) { value ->
                                        update { it.copy(autoDownloadLiked = value) }
                                        if (value) vm.downloadLikedCollection()
                                    }
                                    OutlinedButton(onClick = vm::downloadLikedCollection) { Text("立即缓存全部「喜欢的音乐」") }
                                    Text("下载音质", style = MaterialTheme.typography.titleSmall)
                                    CatalogFilters(DownloadQuality.entries, options.downloadQuality, DownloadQuality::label) { quality ->
                                        update { it.copy(downloadQuality = quality) }
                                    }
                                    if (vm.externalDownloadsAvailable) {
                                        SettingsSwitch("新下载保存到应用的外部存储", options.externalDownloads) { value ->
                                            update { it.copy(externalDownloads = value) }
                                        }
                                        Text("已有下载仍可在离线音乐中播放。", color = Muted, fontSize = 13.sp)
                                    }
                                }
                                SettingsGroup("播放记录") {
                                    SettingsSwitch("同步到 YouTube Music 账号", options.syncAccountHistory) { value ->
                                        update { it.copy(syncAccountHistory = value) }
                                    }
                                    Text("登录后，手机上持续播放的歌曲会提交给 Google。", color = Muted, fontSize = 13.sp)
                                }
                                SettingsGroup("队列与播放控制") {
                                    SettingsSwitch("队列防重复", options.preventDuplicates) { value ->
                                        update { it.copy(preventDuplicates = value) }
                                    }
                                    SettingsSwitch("持久化随机播放模式", options.persistentShuffle) { value ->
                                        update { it.copy(persistentShuffle = value) }
                                    }
                                    SettingsSwitch("歌单或广播结束时自动续播相似歌曲", options.autoplaySimilar) { value ->
                                        update { it.copy(autoplaySimilar = value) }
                                    }
                                    SettingsSwitch("SponsorBlock · 跳过非音乐片段", options.sponsorBlock) { value ->
                                        update { it.copy(sponsorBlock = value) }
                                    }
                                    SettingsSwitch("队列显示「回到当前歌曲」", options.jumpToPlaying) { value ->
                                        update { it.copy(jumpToPlaying = value) }
                                    }
                                }
                                OutlinedButton(onClick = { showEqualizer = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (eq.enabled) "均衡器 · 10 段已开启" else "均衡器 · 10 段")
                                }
                                OutlinedButton(onClick = { showEffects = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("音效与变速 · ${"%.2f".format(options.playbackSpeed)}x · ${options.reverbPreset}")
                                }
                                SettingsGroup("艺人屏蔽") {
                                    BlockedArtistsSettingsGroup(
                                        blocked = options.blockedArtists,
                                        onAdd = vm::blockArtist,
                                        onRemove = vm::unblockArtist,
                                    )
                                }
                            }
                            "歌词" -> {
                                SettingsGroup("歌词翻译语言") {
                                    LyricTranslationLanguage(vm.translator)
                                }
                                SettingsGroup("Better Lyrics") {
                                    SettingsSwitch("每日启动时验证 Better Lyrics", options.dailyBetterVerification) { value ->
                                        update { it.copy(dailyBetterVerification = value) }
                                    }
                                    Text("每天首次联网打开应用时显示验证。", color = Muted, fontSize = 13.sp)
                                    OutlinedButton(onClick = verifyBetter) { Text("验证 Better Lyrics") }
                                }
                                SettingsGroup("歌词库与预加载") {
                                    SettingsSwitch("预加载下一首歌词", options.lyricsPrefetch) { value -> update { it.copy(lyricsPrefetch = value) } }
                                    Text("手机播放时提前准备队列中的下一首。", color = Muted, fontSize = 13.sp)
                                    OutlinedButton(onClick = { showLibrary = true }, modifier = Modifier.fillMaxWidth()) { Text("打开歌词库") }
                                }
                                SettingsGroup("显示") {
                                    SettingsSwitch("自动跟随当前句", options.lyricsFollow) { value -> update { it.copy(lyricsFollow = value) } }
                                    SettingsSwitch("显示译文", options.lyricsTranslation) { value -> update { it.copy(lyricsTranslation = value) } }
                                    SettingsSwitch("显示罗马音", options.lyricsRomanization) { value -> update { it.copy(lyricsRomanization = value) } }
                                    SettingsSwitch("逐字渐进", options.lyricsAnimation) { value -> update { it.copy(lyricsAnimation = value) } }
                                    SettingsSwitch("点击歌词跳转进度", options.lyricsTapToSeek) { value -> update { it.copy(lyricsTapToSeek = value) } }
                                    var scale by remember { mutableStateOf<Float?>(null) }
                                    val displayedSize = ((scale ?: options.lyricsSize.toFloat()) / 5f + .5f).toInt() * 5
                                    Text("字号 · $displayedSize%")
                                    DeskSlider(scale ?: options.lyricsSize.toFloat(), { scale = it }, valueRange = 80f..160f,
                                        onValueChangeFinished = {
                                            scale?.let { value -> update { it.copy(lyricsSize = ((value / 5f + .5f).toInt() * 5).coerceIn(80, 160)) } }
                                            scale = null
                                        })
                                }
                                SettingsGroup("桌面悬浮歌词 · 当前歌曲悬浮窗") {
                                    FloatingWindowsSettingsGroup(options, update, onResetOverlay = vm::resetOverlayPosition)
                                }
                                TranslationSettings(vm.translator)
                                SettingsGroup("自动查询来源") {
                                    Text("关闭后停止自动查询，手动搜索和已指定的版本仍可使用。", fontSize = 13.sp, color = Muted)
                                    order.filterNot { it == "电脑缓存" || it == "本地歌词" }.forEach { name ->
                                        SettingsSwitch(name, name !in disabled) { enabled -> vm.setLyricSourceEnabled(name, enabled) }
                                    }
                                    TextButton(onClick = { showOrder = true }) { Text("调整来源顺序") }
                                }
                            }
                            "常规" -> {
                                SettingsGroup("网络代理 (HTTP / SOCKS5)") {
                                    NetworkProxyGroup(options, update)
                                }
                                SettingsGroup("YouTube Music 账号") {
                                    TextButton(onClick = openAccount) { Text("管理账号与同步歌单") }
                                }
                            }
                            "外观" -> {
                                SettingsGroup("界面与动态外观") {
                                    AppearanceOverridesGroup(options, update)
                                }
                                ThemeGallery(theme, setTheme)
                            }
                            "设备" -> {
                                val connectHost by vm.connectHost.collectAsStateWithLifecycle()
                                val devicesState by vm.devices.collectAsStateWithLifecycle()
                                val colors = MaterialTheme.colorScheme
                                val devScope = rememberCoroutineScope()
                                LaunchedEffect(vm, devicesState.connected) {
                                    if (devicesState.connected != null) return@LaunchedEffect
                                    while (isActive) {
                                        vm.discover()
                                        delay(2500)
                                    }
                                }
                                SettingsGroup("手机与电脑互联") {
                                    val localIp = remember { app.ytmdesk.android.connect.ConnectClient.localLanIp() }
                                    Text("1. 在电脑端打开 YTM Desk Next → 设置 → 设备", color = Muted, fontSize = 13.sp)
                                    Text("2. 扫描此手机并连接后，在下方输入电脑端显示的 6 位数字配对码", color = Muted, fontSize = 13.sp)
                                    if (!localIp.isNullOrBlank()) {
                                        RawText("${strings("本机局域网 IP")}: $localIp", color = Muted, fontSize = 12.sp)
                                    }
                                    SettingsSwitch("允许其他设备发现并控制此手机", options.allowRemoteHost, change = vm::setAllowRemoteHost)
                                    connectHost.pendingConfirm?.let { confirm ->
                                        var verifyCode by remember(confirm.requestId) { mutableStateOf("") }
                                        var codeMismatch by remember(confirm.requestId) { mutableStateOf(false) }
                                        Column(
                                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.primaryContainer.copy(alpha = 0.85f)).padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text("请输入「${confirm.peerName}」屏幕上显示的 6 位数字配对码：", color = colors.onPrimaryContainer, fontSize = 13.sp)
                                            SixDigitPinInput(
                                                value = verifyCode,
                                                onValueChange = { verifyCode = it; codeMismatch = false },
                                                isError = codeMismatch,
                                            )
                                            if (codeMismatch) Text("配对码不匹配，请核对对方设备显示的 6 位数字。", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    modifier = Modifier.weight(1f),
                                                    enabled = verifyCode.length == 6,
                                                    onClick = {
                                                        if (verifyCode == confirm.code) vm.decideHostPairing(confirm.requestId, true)
                                                        else codeMismatch = true
                                                    },
                                                ) { Text("验证并允许配对") }
                                                OutlinedButton(onClick = { vm.decideHostPairing(confirm.requestId, false) }) { Text("拒绝") }
                                            }
                                        }
                                    }
                                    Button(onClick = vm::openHostPairing, enabled = connectHost.pendingConfirm == null) {
                                        Text(if (connectHost.pairingOpen) "配对开放中 (${connectHost.pairingRemainingSec}s)" else "生成配对码 (90秒)")
                                    }
                                    if (connectHost.notice.isNotBlank()) Text(connectHost.notice, color = Muted, fontSize = 12.sp)
                                }
                                SettingsGroup("输入 6 位配对码连接电脑") {
                                    var linkPin by rememberSaveable { mutableStateOf("") }
                                    Text("1. 在电脑端打开 YTM Desk Next → 设置 → 设备 → 生成配对码", color = Muted, fontSize = 12.sp)
                                    Text("2. 输入电脑端显示的 6 位数字", color = Muted, fontSize = 12.sp)
                                    SixDigitPinInput(value = linkPin, onValueChange = { linkPin = it })
                                    Button(
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = linkPin.length == 6 && !devicesState.busy,
                                        onClick = { vm.pairWithPin(linkPin) },
                                    ) { Text(if (devicesState.busy) "正在连接…" else "连接") }
                                    (devicesState.error ?: devicesState.connectionWarning)?.let {
                                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                    }
                                }
                                SettingsGroup("发现附近的电脑 / 手机") {
                                    var manualIp by rememberSaveable { mutableStateOf("") }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = manualIp,
                                            onValueChange = { manualIp = it },
                                            modifier = Modifier.weight(1f),
                                            singleLine = true,
                                            placeholder = { Text("输入电脑 IP（如 192.168.0.118）") },
                                        )
                                        OutlinedButton(
                                            enabled = !devicesState.busy && manualIp.trim().matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")),
                                            onClick = { devScope.launch { vm.discoverIp(manualIp) } },
                                        ) { Text("直连") }
                                    }
                                    if (devicesState.hosts.isEmpty()) {
                                        Text("正在查找同一 Wi-Fi 下的设备…", color = Muted, fontSize = 12.sp)
                                    } else {
                                        devicesState.hosts.forEach { host ->
                                            val paired = host.id in devicesState.pairedHosts
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant.copy(alpha = 0.45f)).padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    RawText(host.name, fontWeight = FontWeight.SemiBold)
                                                    RawText(host.address, color = Muted, fontSize = 11.sp)
                                                }
                                                TextButton(onClick = { vm.pair(host) }, enabled = !devicesState.busy && (paired || host.pairing)) {
                                                    Text(if (paired) "连接" else if (host.pairing) "配对" else "待开放")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            "集成与同步" -> {
                                ListeningSettings(vm.listening)
                                SettingsGroup("Discord 状态") {
                                    val discord = vm.discordAuthorization
                                    val authorization by discord.status.collectAsStateWithLifecycle()
                                    val awaiting = authorization.phase == DiscordAuthorization.Phase.AWAITING
                                    val verifying = authorization.phase == DiscordAuthorization.Phase.VERIFYING
                                    Text("在应用内打开 Discord 网页授权。手机无需安装 Discord。", color = Muted, fontSize = 13.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = authorizeDiscord, enabled = !awaiting && !verifying) {
                                            Text(if (authorization.phase == DiscordAuthorization.Phase.IDLE) "登录 Discord" else "重新登录 Discord")
                                        }
                                        if (awaiting) TextButton(onClick = discord::cancel) { Text("取消授权") }
                                    }
                                    if (awaiting || verifying) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (authorization.message.isNotBlank()) Text(authorization.message, color = Muted, fontSize = 13.sp)
                                    if (authorization.phase == DiscordAuthorization.Phase.SETUP_REQUIRED) {
                                        Text("此应用需要先在 Discord 开发者后台开通 Social SDK，才能验证手机独立发布权限。",
                                            color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                                    }
                                    SettingsSwitch("通过配对电脑显示手机播放状态", options.discordRelay) { enabled ->
                                        update { it.copy(discordRelay = enabled) }
                                    }
                                    val relay by vm.presenceStatus.collectAsStateWithLifecycle()
                                    if (options.discordRelay) Text(relay, color = Muted, fontSize = 13.sp)
                                    DiscordCustomizationGroup(options, update)
                                    Text("手机播放时，使用同一 Wi-Fi 上的已配对电脑和 Discord 桌面客户端。请在电脑启用 Discord 状态。控制电脑播放时由电脑自行更新。", color = Muted, fontSize = 13.sp)
                                }
                            }
                            "数据与存储" -> {
                                SettingsGroup("存储空间管理") {
                                    StorageBreakdownGroup(vm)
                                }
                                SettingsGroup("个人听歌统计") {
                                    DetailedStatsGroup(vm)
                                }
                                SettingsGroup("备份与恢复") {
                                    val backupMgr = remember(context) { DeskBackupManager(context.applicationContext) }
                                    val updater = remember(context) { AppUpdateChecker(context.applicationContext) }
                                    val backupScope = rememberCoroutineScope()
                                    var updateChecking by remember { mutableStateOf(false) }
                                    var foundUpdate by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
                                    var updateInstalling by remember { mutableStateOf(false) }
                                    val exportBackupLauncher = rememberLauncherForActivityResult(
                                        ActivityResultContracts.CreateDocument("application/json")
                                    ) { uri ->
                                        if (uri != null) backupScope.launch {
                                            runCatching { backupMgr.exportToUri(uri) }
                                                .onSuccess { android.widget.Toast.makeText(context, strings("配置与歌词备份成功"), android.widget.Toast.LENGTH_SHORT).show() }
                                                .onFailure { android.widget.Toast.makeText(context, strings("备份失败: ${it.message}"), android.widget.Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                    val importBackupLauncher = rememberLauncherForActivityResult(
                                        ActivityResultContracts.OpenDocument()
                                    ) { uri ->
                                        if (uri != null) backupScope.launch {
                                            runCatching { backupMgr.importFromUri(uri) }
                                                .onSuccess { msg -> android.widget.Toast.makeText(context, "${strings(msg)} (${strings("重启生效")})", android.widget.Toast.LENGTH_LONG).show() }
                                                .onFailure { android.widget.Toast.makeText(context, strings("恢复失败: ${it.message}"), android.widget.Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            runCatching { exportBackupLauncher.launch("YTM-Desk-backup-${LocalDateTime.now().toLocalDate()}.json") }
                                        }) { Text("导出完整备份") }
                                        OutlinedButton(onClick = {
                                            runCatching { importBackupLauncher.launch(arrayOf("application/json", "*/*")) }
                                        }) { Text("导入备份恢复") }
                                    }
                                    TextButton(onClick = {
                                        backupScope.launch {
                                            val f = backupMgr.writeAutoBackup()
                                            android.widget.Toast.makeText(context, strings("已写入本地备份：${f.name}"), android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    }) { Text("立即写入应用内自动备份快照") }
                                }
                            }
                            "关于" -> {
                                val updater = remember(context) { AppUpdateChecker(context.applicationContext) }
                                val updateScope = rememberCoroutineScope()
                                var updateChecking by remember { mutableStateOf(false) }
                                var foundUpdate by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
                                var updateInstalling by remember { mutableStateOf(false) }
                                SettingsGroup("版本与更新") {
                                    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                                    Text("YTM Desk Next ${version.orEmpty()}", color = Muted, fontSize = 13.sp)
                                    SettingsSwitch("检查预览版更新 (Preview / Beta)", options.includeBetaUpdates) { value ->
                                        update { it.copy(includeBetaUpdates = value) }
                                    }
                                    Button(
                                        enabled = !updateChecking,
                                        onClick = {
                                            updateChecking = true
                                            updateScope.launch {
                                                runCatching { updater.checkForUpdates(options.includeBetaUpdates) }
                                                    .onSuccess { info ->
                                                        if (info != null) foundUpdate = info
                                                        else android.widget.Toast.makeText(context, strings("当前已是最新版本 (${updater.currentVersion()})"), android.widget.Toast.LENGTH_SHORT).show()
                                                    }
                                                    .onFailure { android.widget.Toast.makeText(context, strings(it.message ?: "检查更新失败"), android.widget.Toast.LENGTH_SHORT).show() }
                                                updateChecking = false
                                            }
                                        },
                                    ) { Text(if (updateChecking) "正在检查 GitHub 发布…" else "检查应用更新 (${updater.currentVersion()})") }

                                    foundUpdate?.let { info ->
                                        AlertDialog(
                                            onDismissRequest = { if (!updateInstalling) foundUpdate = null },
                                            title = { Text("发现新版本 ${info.versionTag}" + if (info.isPrerelease) " (Preview)" else "") },
                                            text = {
                                                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    RawText(info.changelog.ifBlank { strings("包含新功能与问题修复。") }, fontSize = 13.sp)
                                                }
                                            },
                                            dismissButton = {
                                                TextButton(enabled = !updateInstalling, onClick = { foundUpdate = null }) { Text("稍后") }
                                            },
                                            confirmButton = {
                                                val uriHandler = LocalUriHandler.current
                                                TextButton(
                                                    enabled = !updateInstalling,
                                                    onClick = {
                                                        val apk = info.apkDownloadUrl
                                                        if (apk != null) {
                                                            updateInstalling = true
                                                            updateScope.launch {
                                                                runCatching { updater.downloadAndInstall(apk) }
                                                                    .onFailure { android.widget.Toast.makeText(context, strings(it.message ?: "下载失败"), android.widget.Toast.LENGTH_SHORT).show() }
                                                                updateInstalling = false
                                                                foundUpdate = null
                                                            }
                                                        } else {
                                                            runCatching { uriHandler.openUri(info.htmlUrl) }
                                                            foundUpdate = null
                                                        }
                                                    },
                                                ) { Text(if (updateInstalling) "正在下载 APK…" else if (info.apkDownloadUrl != null) "下载并安装" else "打开发布页") }
                                            },
                                        )
                                    }
                                }
                                SettingsGroup("开发者与诊断日志") {
                                    TextButton(onClick = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("YTM Desk diagnostics", app.ytmdesk.android.core.Diagnostics.snapshot()))
                                        android.widget.Toast.makeText(context, strings("诊断信息已复制"), android.widget.Toast.LENGTH_SHORT).show()
                                    }) { Text("复制诊断信息") }
                                    TextButton(onClick = shareDiagnostics) { Text("分享诊断日志") }
                                    TextButton(onClick = uploadDiagnostics, enabled = !uploadingDiagnostics) {
                                        Text(if (uploadingDiagnostics) "正在上传..." else "上传生成在线链接")
                                    }
                                    TextButton(onClick = { showLogs = true }) { Text("查看近期诊断日志") }
                                    TextButton(onClick = exportDiagnostics, enabled = !exportingDiagnostics) { Text("导出诊断日志") }
                                }
                            }
                        }
                    }
                }
                }
                }
            }
            }
        }
    }
    if (showEffects) AudioEffectsDialog(vm, remote) { showEffects = false }
    if (showLogs) DiagnosticLogsDialog { showLogs = false }
}

@Composable
private fun ListeningSettings(sync: app.ytmdesk.android.playback.ListeningSync) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by sync.status.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val brainz = app.ytmdesk.android.playback.ListeningSync.Provider.ListenBrainz
    val last = app.ytmdesk.android.playback.ListeningSync.Provider.LastFm
    fun run(work: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = ""
            try { work() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "未完成，请检查帐号凭据、浏览器授权和网络连接。" }
            finally { busy = false }
        }
    }
    SettingsGroup("听歌记录同步") {
        Text("同步手机播放过的歌曲。已连接服务才会收到听歌记录。", color = Muted, fontSize = 13.sp)
        if (status.pending > 0) Text("待提交 ${status.pending} 条")
        status.result.takeIf(String::isNotBlank)?.let { Text(it) }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
        Text(if (brainz in status.connected) "ListenBrainz · 已连接" else "ListenBrainz")
        if (brainz in status.connected) {
            TextButton(enabled = !busy, onClick = { run { sync.disconnect(brainz) } }) { Text("断开 ListenBrainz") }
        } else {
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("ListenBrainz Token") },
                singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            TextButton(enabled = !busy && token.isNotBlank(), onClick = { run { sync.connectListenBrainz(token); token = "" } }) { Text("连接 ListenBrainz") }
        }
        HorizontalDivider()
        Text(if (last in status.connected) "Last.fm · 已连接" else "Last.fm")
        if (last in status.connected) {
            TextButton(enabled = !busy, onClick = { run { sync.disconnect(last) } }) { Text("断开 Last.fm") }
        } else {
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Last.fm API Key") }, singleLine = true)
            OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), label = { Text("Last.fm Shared Secret") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Row {
                TextButton(enabled = !busy && key.isNotBlank() && secret.isNotBlank(), onClick = {
                    run {
                        val url = sync.authorizeLastFm(key, secret)
                        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        message = "在浏览器允许后，返回点「完成授权」。"
                    }
                }) { Text("打开授权") }
                TextButton(enabled = !busy, onClick = { run { sync.finishLastFm(); key = ""; secret = "" } }) { Text("完成授权") }
            }
        }
    }
}

@Composable
private fun SixDigitPinInput(value: String, onValueChange: (String) -> Unit, isError: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = { raw -> onValueChange(raw.filter(Char::isDigit).take(6)) },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
        ),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        decorationBox = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(6) { idx ->
                    val ch = value.getOrNull(idx)?.toString().orEmpty()
                    val active = idx == value.length.coerceAtMost(5)
                    val borderColor = when {
                        isError -> colors.error
                        active -> Accent
                        else -> colors.outlineVariant.copy(alpha = 0.45f)
                    }
                    Box(
                        modifier = Modifier.weight(1f).height(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surface.copy(alpha = 0.72f))
                            .border(if (active || isError) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        RawText(
                            ch,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Panel.copy(alpha = 0.88f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            content()
        }
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val description = LocalDeskStrings.current(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = enabled, modifier = Modifier.semantics { contentDescription = description })
    }
}

internal data class OfflineUiContext(
    val isOffline: Boolean = false,
    val downloadedIds: Set<String> = emptySet(),
    val resolveCover: (String, String) -> String = { _, url -> url },
)

internal val LocalOfflineUi = staticCompositionLocalOf { OfflineUiContext() }

@Composable
private fun Cover(track: Track, modifier: Modifier, corner: Int = 6) {
    val coverModel = LocalOfflineUi.current.resolveCover(track.id, track.artwork)
    AsyncImage(coverModel, "${track.title} 封面", modifier.clip(RoundedCornerShape(corner.dp)).background(Panel), contentScale = ContentScale.Crop)
}

internal val LocalTrackQuickAction = staticCompositionLocalOf<((Track, String, Int?) -> Unit)?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TrackRow(track: Track, selected: Boolean, enabled: Boolean, queueIndex: Int? = null, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ctxMenu = LocalContextMenu.current
    val quickAction = LocalTrackQuickAction.current
    val offlineUi = LocalOfflineUi.current
    val isDownloaded = track.id in offlineUi.downloadedIds
    val isPlayableOffline = isDownloaded || track.id.startsWith("local:")
    val dimmed = offlineUi.isOffline && !isPlayableOffline
    val haptics = LocalHapticFeedback.current
    var dragX by remember(track.id, queueIndex) { mutableFloatStateOf(0f) }
    val showNextHint = dragX > 36f
    val showRemoveHint = queueIndex != null && dragX < -36f
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))) {
        if (showNextHint || showRemoveHint) {
            Row(
                Modifier.matchParentSize()
                    .background(if (showNextHint) colors.primaryContainer else colors.errorContainer)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (showNextHint) Arrangement.Start else Arrangement.End,
            ) {
                Text(
                    if (showNextHint) "下一首播放" else "移除",
                    color = if (showNextHint) colors.onPrimaryContainer else colors.onErrorContainer,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Row(Modifier.fillMaxWidth()
            .graphicsLayer {
                translationX = dragX * 0.55f
                alpha = if (dimmed) 0.45f else 1f
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primaryContainer else colors.surface.copy(alpha = .50f))
            .pointerInput(track.id, queueIndex, enabled) {
                if (!enabled || quickAction == null) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX > 110f) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            quickAction(track, "next", queueIndex)
                        } else if (queueIndex != null && dragX < -110f) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            quickAction(track, "remove", queueIndex)
                        }
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { _, dragAmount ->
                    val minDrag = if (queueIndex != null) -160f else 0f
                    dragX = (dragX + dragAmount).coerceIn(minDrag, 160f)
                }
            }
            .combinedClickable(
                enabled = enabled,
                onClick = click,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    ctxMenu.openTrack(track, queueIndex)
                },
            ).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track, Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                RawText(track.title, color = if (selected) Accent else Ink, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                RawText(track.artist, color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (isDownloaded) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.secondaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text(
                        "已离线",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaPageTabs(lyrics: Boolean, choose: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val frame = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)
        .clip(frame).background(colors.surfaceVariant).border(1.dp, colors.outlineVariant, frame).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (target in listOf(false, true)) {
            val selected = lyrics == target
            val color by animateColorAsState(if (selected) Accent else Muted, tween(200), label = "media_tab_color")
            val bg by animateColorAsState(if (selected) colors.primaryContainer else Color.Transparent, tween(220), label = "media_tab_bg")
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(bg)
                .selectable(selected, role = Role.Tab, onClick = { choose(target) }).height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
                PlayerIcon(if (target) Glyph.Lyrics else Glyph.Cover, null, color, 18)
                Text(if (target) "歌词" else "音乐", color = color,
                    fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun TransportControls(state: DeskState, devices: DevicesState, vm: DeskViewModel, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val playScale by animateFloatAsState(
        targetValue = if (playPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "play_btn_scale",
    )
    val playCorner by animateDpAsState(
        targetValue = if (compact) (if (state.playing) 13.dp else 21.dp) else (if (state.playing) 20.dp else 32.dp),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "play_btn_corner",
    )
    Row(
        modifier = if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = if (compact) Arrangement.spacedBy(2.dp) else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) PlayerButton(Glyph.Shuffle,
            if (state.shuffle) "关闭随机播放" else "开启随机播放",
            if (state.shuffle) Accent else Muted, !devices.busy, active = state.shuffle, onClick = vm::shuffle)
        PlayerButton(Glyph.Previous, "上一首", Ink, !devices.busy, onClick = vm::previous)
        val playShape = RoundedCornerShape(playCorner)
        Surface(
            onClick = vm::toggle,
            enabled = !devices.busy,
            interactionSource = playInteraction,
            shape = playShape,
            color = Accent,
            modifier = Modifier
                .size(if (compact) 42.dp else 64.dp)
                .graphicsLayer { scaleX = playScale; scaleY = playScale }
                .shadow(if (compact) 0.dp else 7.dp, playShape),
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = state.playing,
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(tween(180, easing = FastOutSlowInEasing), initialScale = 0.72f))
                            .togetherWith(fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.72f))
                    },
                    label = "play_pause_glyph",
                ) { isPlaying ->
                    PlayerIcon(
                        if (isPlaying) Glyph.Pause else Glyph.Play,
                        if (isPlaying) "暂停" else "播放",
                        colors.onPrimary,
                        if (compact) 23 else 32,
                    )
                }
            }
        }
        PlayerButton(Glyph.Next, "下一首", Ink, !devices.busy &&
            (devices.connected != null || state.index < state.queue.lastIndex || state.shuffle || state.repeat == 2), onClick = vm::next)
        if (!compact) PlayerButton(if (state.repeat == 1) Glyph.RepeatOne else Glyph.Repeat,
            when (state.repeat) { 1 -> "单曲循环"; 2 -> "列表循环"; else -> "循环关闭" },
            if (state.repeat != 0) Accent else Muted, !devices.busy, active = state.repeat != 0, onClick = vm::repeat)
    }
}

@Composable
private fun NowPlaying(state: DeskState, vm: DeskViewModel, theme: DeskTheme, modifier: Modifier, sideBySide: Boolean = false) {
    val devices by vm.devices.collectAsStateWithLifecycle()
    val localQuality by vm.quality.collectAsStateWithLifecycle()
    val mvVideoUrl by vm.mvVideoUrl.collectAsStateWithLifecycle()
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val colors = MaterialTheme.colorScheme
    val track = state.current ?: return
    val uriHandler = LocalUriHandler.current
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < 350 || configuration.screenHeightDp < 520
    var seek by remember(track.id) { mutableStateOf<Float?>(null) }
    var volume by remember { mutableStateOf<Float?>(null) }
    var showQualityDetail by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }
    var showSimilar by remember { mutableStateOf(false) }
    var showEffects by remember { mutableStateOf(false) }
    var showLyricsManager by remember { mutableStateOf(false) }
    var mvRequested by remember(track.id) { mutableStateOf(false) }
    var mvFullscreen by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(track.id, options.preferVideo, mvRequested) {
        if ((options.preferVideo || mvRequested) && devices.connected == null && !track.id.startsWith("local:")) {
            vm.loadMvVideoFor(track.id)
        } else if (!options.preferVideo && !mvRequested) {
            vm.clearMvVideo()
        }
    }
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(options.showClock, options.clockFormat24h) {
        if (!options.showClock) { clockText = ""; return@LaunchedEffect }
        val fmt = java.text.SimpleDateFormat(if (options.clockFormat24h) "HH:mm" else "hh:mm a", java.util.Locale.getDefault())
        while (true) {
            clockText = fmt.format(java.util.Date())
            kotlinx.coroutines.delay(15_000L)
        }
    }
    val playStateScale by animateFloatAsState(
        targetValue = if (state.playing) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
        label = "play_state_scale",
    )
    val artworkPulse = playStateScale * if (!options.performanceMode && options.animatedArtwork && state.playing && !compact) {
        rememberInfiniteTransition(label = "artwork_pulse").animateFloat(
            initialValue = 1f,
            targetValue = 1.032f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
            label = "artwork_scale",
        ).value
    } else 1f
    val isExpressive = options.playerStyle == "expressive"
    val isImmersive = options.playerStyle == "immersive"
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(
            start = if (compact || isImmersive) 8.dp else 24.dp,
            end = if (compact || isImmersive) 8.dp else 24.dp,
            top = if (compact) 2.dp else 12.dp,
            bottom = if (compact) 14.dp else 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else if (isExpressive) 14.dp else 12.dp),
    ) {
        if (options.showClock && clockText.isNotEmpty() && !compact) item {
            RawText(clockText, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (!compact) item {
            val frameRadius = when {
                isImmersive -> 18
                isExpressive -> (options.cornerRadiusDp + 16).coerceIn(18, 36)
                else -> (options.cornerRadiusDp + 10).coerceIn(12, 32)
            }
            val frame = RoundedCornerShape(frameRadius.dp)
            val ctxMenu = LocalContextMenu.current
            val haptics = LocalHapticFeedback.current
            val activeMv = mvVideoUrl?.takeIf { it.first == track.id && (options.preferVideo || mvRequested) }?.second
            if (activeMv != null && !mvFullscreen) {
                Surface(
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(frame)
                        .border(1.dp, colors.outlineVariant, frame),
                    shape = frame,
                    color = Color.Black,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        SyncedMutedMvPlayer(
                            url = activeMv,
                            playing = state.playing,
                            positionMs = state.position,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = .58f),
                                modifier = Modifier.clickable { mvFullscreen = true },
                            ) { Text("全屏 MV", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) }
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = .58f),
                                modifier = Modifier.clickable { mvRequested = false; vm.clearMvVideo() },
                            ) { Text("切回封面", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) }
                        }
                    }
                }
            } else {
                @OptIn(ExperimentalFoundationApi::class)
                Box(
                    Modifier.fillMaxWidth()
                        .then(if (isImmersive) Modifier.clip(frame) else Modifier.clip(frame).deskGradient(theme).border(1.dp, if (isExpressive) colors.primary.copy(alpha = .38f) else colors.outlineVariant, frame))
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                ctxMenu.openTrack(track, state.index.takeIf { it >= 0 && devices.connected == null })
                            },
                        )
                        .padding(if (isImmersive) 0.dp else 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = track,
                        contentKey = { it.id },
                        transitionSpec = {
                            (fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                                scaleIn(spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.93f))
                                .togetherWith(
                                    fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                        scaleOut(tween(180, easing = FastOutSlowInEasing), targetScale = 0.95f),
                                )
                        },
                        label = "now_playing_cover",
                    ) { shownTrack ->
                        Cover(
                            shownTrack,
                            Modifier
                                .then(if (isImmersive) Modifier.fillMaxWidth() else Modifier.widthIn(max = if (sideBySide) 246.dp else 330.dp).fillMaxWidth())
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    scaleX = artworkPulse
                                    scaleY = artworkPulse
                                }
                                .shadow(if (isExpressive) 18.dp else 12.dp, RoundedCornerShape(options.cornerRadiusDp.dp)),
                            corner = if (isImmersive) 18 else options.cornerRadiusDp,
                        )
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val nowCtxMenu = LocalContextMenu.current
                if (compact) Cover(
                    track,
                    Modifier.padding(end = 10.dp).size(if (sideBySide) 68.dp else 50.dp)
                        .shadow(8.dp, RoundedCornerShape(((options.cornerRadiusDp / 2).coerceAtLeast(8)).dp)),
                    corner = (options.cornerRadiusDp / 2).coerceAtLeast(8),
                )
                Column(Modifier.weight(1f)) {
                    RawText(track.title, fontSize = if (compact) 16.sp else if (isExpressive) 29.sp else 27.sp,
                        lineHeight = if (compact) 20.sp else 33.sp,
                        fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                    RawText(
                        track.artist,
                        color = colors.primary,
                        fontSize = if (compact) 13.sp else 15.sp,
                        modifier = Modifier
                            .padding(top = if (compact) 2.dp else 4.dp)
                            .clickable(enabled = track.artist.isNotBlank()) {
                                nowCtxMenu.openArtist(track.artist, track.id.takeIf { it.length == 11 })
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (compact) {
                        val quality = (if (devices.connected == null) localQuality else state.remoteQuality)?.takeIf { it.trackId == track.id }
                        quality?.description()?.takeIf { it.isNotBlank() }?.let {
                            Text("$it · 详情", color = colors.secondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp).clip(CircleShape)
                                    .background(colors.secondaryContainer)
                                    .clickable { showQualityDetail = true }
                                    .padding(horizontal = 8.dp, vertical = 2.dp))
                        }
                    }
                }
                val saved = state.downloads.any { it.id == track.id }
                if (devices.connected == null && !track.id.startsWith("local:")) PlayerButton(if (saved) Glyph.Check else Glyph.Download, if (saved) "已下载" else "下载歌曲",
                    if (saved) Accent else Muted, !saved && state.downloading == null, onClick = vm::downloadCurrent)
            }
            if (!compact) {
                val quality = (if (devices.connected == null) localQuality else state.remoteQuality)?.takeIf { it.trackId == track.id }
                quality?.description()?.takeIf { it.isNotBlank() }?.let {
                    Text("$it · 详情", color = colors.secondary, fontSize = 11.sp,
                        modifier = Modifier.padding(top = 8.dp).clip(CircleShape)
                            .background(colors.secondaryContainer)
                            .clickable { showQualityDetail = true }
                            .padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            if (state.downloading != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            state.offlineNotice?.takeIf { !compact }?.let { Text(it, color = Muted, fontSize = 12.sp) }
        }
        item {
            val controlRadius = if (compact) 16 else if (isExpressive) (options.cornerRadiusDp + 14).coerceIn(18, 34) else (options.cornerRadiusDp + 6).coerceIn(12, 28)
            val controlShape = RoundedCornerShape(controlRadius.dp)
            Column(Modifier.fillMaxWidth().clip(controlShape).background(if (isImmersive) colors.surface.copy(alpha = .76f) else colors.surface)
                .border(1.dp, if (isExpressive) colors.primary.copy(alpha = .28f) else colors.outlineVariant, controlShape)
                .padding(horizontal = if (compact) 10.dp else 15.dp, vertical = if (compact) 4.dp else if (isExpressive) 12.dp else 9.dp)) {
                DeskSlider(value = seek ?: state.position.toFloat(), onValueChange = { seek = it },
                    onValueChangeFinished = { seek?.let { vm.seek(it.toLong()) }; seek = null },
                    valueRange = 0f..state.duration.coerceAtLeast(1).toFloat(),
                    enabled = state.duration > 0 && !devices.busy,
                    wavy = options.wavyProgressBar,
                    activeMoving = state.playing)
                Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(time(seek?.toLong() ?: state.position), color = Muted, fontSize = if (compact) 10.sp else 12.sp)
                    Text(time(state.duration), color = Muted, fontSize = if (compact) 10.sp else 12.sp)
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TransportControls(state, devices, vm, compact = compact)
                }
            }
        }
        state.playbackMessage?.let { message -> item {
            Text(message, color = if (state.playbackError != null) MaterialTheme.colorScheme.error else Accent)
            if (state.playbackError != null && !state.remotePlayback) TextButton(onClick = vm::toggle) { Text("重试播放") }
        } }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { showSimilar = true }) { Text("相似歌曲") }
                OutlinedButton(onClick = { showComments = true }) { Text("留言") }
                OutlinedButton(onClick = { showEffects = true }) {
                    Text(if (options.playbackSpeed != 1f || options.playbackPitch != 0f || options.reverbPreset != "off")
                        "音效 · ${"%.2f".format(options.playbackSpeed)}x" else "音效 / 变速")
                }
                OutlinedButton(onClick = { showLyricsManager = true }) { Text("管理歌词") }
                if (devices.connected == null && !track.id.startsWith("local:")) {
                    val pcKaraokeActive by vm.pcKaraokeActive.collectAsStateWithLifecycle()
                    val pcKaraokeMix by vm.pcKaraokeVocalMix.collectAsStateWithLifecycle()
                    if (vm.hasKnownPcHost()) {
                        OutlinedButton(onClick = vm::togglePcGpuKaraoke) {
                            Text(if (pcKaraokeActive) "关闭 PC AI 伴奏" else "PC 独显 AI 伴奏")
                        }
                    }
                    if (pcKaraokeActive) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("${strings("导唱比例")} ${(pcKaraokeMix * 100).toInt()}%", fontSize = 12.sp, color = Muted)
                            var mixDraft by remember(pcKaraokeMix) { mutableFloatStateOf(pcKaraokeMix) }
                            DeskSlider(
                                value = mixDraft,
                                onValueChange = { mixDraft = it },
                                modifier = Modifier.weight(1f),
                                onValueChangeFinished = { vm.setPcKaraokeVocalMix(mixDraft) },
                            )
                        }
                    }
                    val mvActive = mvVideoUrl != null && (options.preferVideo || mvRequested)
                    OutlinedButton(onClick = {
                        if (mvActive) {
                            mvRequested = false
                            vm.clearMvVideo()
                        } else {
                            mvRequested = true
                            vm.loadMvVideoFor(track.id)
                        }
                    }) { Text(if (mvActive) "关闭内置 MV" else "播放内置 MV") }
                }
                TextButton(onClick = {
                    val shareUrl = "https://music.youtube.com/watch?v=${track.id}"
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("YTM Track", shareUrl))
                    android.widget.Toast.makeText(context, strings("已复制当前歌曲链接"), android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("分享链接") }
                TextButton(onClick = {
                    runCatching { uriHandler.openUri("https://music.youtube.com/watch?v=${track.id}") }
                }) { Text("网页查看") }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PlayerIcon(Glyph.Volume, if (devices.connected != null) "电脑音量" else "应用音量", Muted, 21)
                DeskSlider(volume ?: state.volume, { volume = it }, modifier = Modifier.weight(1f), enabled = !devices.busy,
                    onValueChangeFinished = { volume?.let(vm::volume); volume = null })
                Text("${((volume ?: state.volume) * 100).toInt()}%", color = Muted, fontSize = 12.sp)
            }
        }
    }
    val currentQuality = (if (devices.connected == null) localQuality else state.remoteQuality)?.takeIf { it.trackId == track.id }
    if (showQualityDetail && currentQuality != null) {
        AudioQualityDetailDialog(currentQuality, devices.connected != null) { showQualityDetail = false }
    }
    if (showComments) TrackCommentsDialog(track, vm) { showComments = false }
    if (showSimilar) SimilarTracksDialog(track, vm) { showSimilar = false }
    if (showEffects) AudioEffectsDialog(vm, devices.connected != null) { showEffects = false }
    if (showLyricsManager) ManualLyricDialog(track, vm) { showLyricsManager = false }
    val fsUrl = mvVideoUrl?.takeIf { it.first == track.id }?.second
    if (mvFullscreen && fsUrl != null) {
        Dialog(onDismissRequest = { mvFullscreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                SyncedMutedMvPlayer(
                    url = fsUrl,
                    playing = state.playing,
                    positionMs = state.position,
                    modifier = Modifier.fillMaxSize(),
                )
                TextButton(
                    onClick = { mvFullscreen = false },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                ) { Text("退出全屏", color = Color.White) }
            }
        }
    }
}

@Composable
private fun SyncedMutedMvPlayer(
    url: String,
    playing: Boolean,
    positionMs: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mvPlayer = remember(url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            prepare()
        }
    }
    DisposableEffect(mvPlayer) {
        onDispose {
            runCatching {
                mvPlayer.stop()
                mvPlayer.release()
            }
        }
    }
    LaunchedEffect(mvPlayer, playing, positionMs) {
        if (mvPlayer.playWhenReady != playing) {
            mvPlayer.playWhenReady = playing
        }
        val drift = kotlin.math.abs(mvPlayer.currentPosition - positionMs)
        if (drift > 1300L && positionMs >= 0L) {
            mvPlayer.seekTo(positionMs)
        }
    }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                mvPlayer.setVideoTextureView(this)
            }
        },
        update = { texture ->
            mvPlayer.setVideoTextureView(texture)
        },
        modifier = modifier,
    )
}
@Composable
private fun LyricsPage(
    state: DeskState,
    devices: DevicesState,
    vm: DeskViewModel,
    theme: DeskTheme,
    modifier: Modifier,
    verifyBetter: () -> Unit,
    sideBySide: Boolean = false,
    compactLandscape: Boolean = false,
) {
    val context = LocalContext.current
    val strings = LocalDeskStrings.current
    val colors = MaterialTheme.colorScheme
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    val showTranslation = options.lyricsTranslation
    val showRoman = options.lyricsRomanization
    var sourcesOpen by remember(state.current?.id) { mutableStateOf(false) }
    var desktopSources by remember(state.current?.id) { mutableStateOf(false) }
    var manualSearch by remember(state.current?.id) { mutableStateOf(false) }
    var sourceOrder by remember { mutableStateOf(false) }
    var lrcEditorOpen by remember(state.current?.id) { mutableStateOf(false) }
    var shareLyricsOpen by remember(state.current?.id) { mutableStateOf(false) }
    var lrcDraft by remember(state.current?.id) { mutableStateOf("") }
    var lrcEditorError by remember(state.current?.id) { mutableStateOf<String?>(null) }
    var diagOpen by remember { mutableStateOf(false) }
    val translatorDiagnostics by vm.translationDiagnostics.collectAsStateWithLifecycle()
    val lrcScope = rememberCoroutineScope()
    var selectionError by remember { mutableStateOf(false) }
    var follow by remember(options.lyricsFollow, state.current?.id) { mutableStateOf(options.lyricsFollow) }
    var importId by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = importId
        if (uri != null && id != null) vm.importLyrics(id, uri)
    }
    val sourceLyrics = if (state.desktopLyricsEnabled) state.desktopLyrics ?: state.lyrics else state.lyrics
    val translated by vm.translated.collectAsStateWithLifecycle()
    val generated = translated?.takeIf { !state.desktopLyricsEnabled && it.lyrics == sourceLyrics }
    val lyrics = remember(sourceLyrics, generated?.rows) {
        val rows = generated?.rows.orEmpty()
        if (rows.isEmpty()) sourceLyrics else sourceLyrics?.copy(lines = sourceLyrics.lines.mapIndexed { index, line ->
            if (line.translation.isNullOrBlank() && index in rows) line.copy(translation = rows[index]) else line
        })
    }
    val trackId = state.current?.id
    val offsetSource = if (state.desktopLyricsEnabled && state.desktopLyrics != null) "desktop:${state.desktopLyricKey ?: lyrics?.source}" else state.selectedSource ?: state.candidates.firstOrNull { it.lyrics === sourceLyrics }?.key
        ?: state.activeLyricService ?: lyrics?.source.orEmpty()
    val offsetRev by vm.preferences.lyricOffsetUpdates.collectAsStateWithLifecycle()
    var offset by remember(trackId, offsetSource, offsetRev) { mutableIntStateOf(trackId?.let { vm.preferences.lyricOffset(it, offsetSource) } ?: 0) }
    fun updateOffset(ms: Int) {
        if (trackId == null) return
        offset = ms.coerceIn(-30_000, 30_000)
        vm.preferences.setLyricOffset(trackId, offsetSource, offset)
    }
    val readings by vm.romanized.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        val headerShape = RoundedCornerShape(if (compactLandscape) 12.dp else 16.dp)
        val choice = state.candidates.firstOrNull { it.key == state.selectedSource }
        val label = when {
            state.desktopLyricsEnabled && state.desktopLyrics != null -> "${lyrics?.source ?: "歌词"} · 电脑"
            choice?.service == "Better Lyrics" && choice.lyrics.source == "LRCLIB" -> "LRCLIB · 来自 Better Lyrics"
            choice?.service == "电脑缓存" -> "${choice.lyrics.source} · 电脑缓存"
            else -> lyrics?.source ?: "歌词"
        }
        if (sideBySide) {
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth()
                    .clip(headerShape).background(colors.surface.copy(alpha = .78f))
                    .border(1.dp, colors.outlineVariant, headerShape)
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    color = colors.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable { selectionError = false; sourcesOpen = true }.padding(vertical = 6.dp),
                )
                if (showTranslation && generated != null && translatorDiagnostics.isNotEmpty()) {
                    TextButton(
                        onClick = { diagOpen = true },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("诊断", fontSize = 11.sp) }
                }
                PlayerButton(Glyph.Source, "切换歌词来源", Accent) { selectionError = false; sourcesOpen = true }
                PlayerButton(Glyph.Follow, if (follow) "关闭自动跟随" else "恢复自动跟随",
                    if (follow) Accent else Muted, active = follow) { follow = !follow }
            }
        } else {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth()
                .clip(headerShape).background(colors.surface.copy(alpha = .90f))
                .border(1.dp, colors.outlineVariant, headerShape).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                state.current?.let { Cover(it, Modifier.size(38.dp), corner = 9) }
                Column(Modifier.weight(1f).padding(start = 9.dp)
                    .clickable { selectionError = false; sourcesOpen = true }.padding(vertical = 9.dp)) {
                    RawText(state.current?.title.orEmpty(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(label, color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PlayerButton(Glyph.Source, "切换歌词来源", Accent) { selectionError = false; sourcesOpen = true }
                PlayerButton(Glyph.Follow, if (follow) "关闭自动跟随" else "恢复自动跟随",
                    if (follow) Accent else Muted, active = follow) { follow = !follow }
            }
        }
        if (state.lyricsLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
        if (!compactLandscape && showTranslation && generated != null) {
            val status = when {
                generated.providers.isNotEmpty() -> {
                    val providers = generated.providers.joinToString(" · ") { strings(it) }
                    when {
                        generated.loading -> strings("$providers · 继续补译中…")
                        generated.missingCount > 0 -> strings("$providers · 尚有 ${generated.missingCount} 行译文未生成")
                        else -> providers
                    }
                }
                generated.loading -> strings("正在查找译文…")
                sourceLyrics?.lines?.any { !it.translation.isNullOrBlank() } == true -> null
                generated.missingCount > 0 -> strings("有 ${generated.missingCount} 行译文暂未生成，可点击重试。")
                else -> strings("此版本暂时没有可用译文。")
            }
            status?.let {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    RawText(it, Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                    if (!generated.loading && generated.missingCount > 0) {
                        TextButton(onClick = vm::retryMissingTranslation, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("只补缺失译文", fontSize = 12.sp)
                        }
                    }
                    if (translatorDiagnostics.isNotEmpty()) {
                        TextButton(onClick = { diagOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("诊断", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (!state.lyricsLoading && lyrics == null) {
            Row(Modifier.fillMaxWidth().padding(if (compactLandscape) 12.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(state.lyricsError ?: "暂无匹配歌词，可以导入本地 LRC。", Modifier.weight(1f), color = Muted, fontSize = if (compactLandscape) 13.sp else 14.sp)
                TextButton(onClick = vm::retryLyricsAndEnrichment) { Text("重新获取") }
            }
        }
        if (lyrics?.instrumental == true && lyrics.lines.isEmpty()) Text("纯音乐", Modifier.padding(if (compactLandscape) 12.dp else 24.dp), color = Muted)
        TimedLyricList(
            lyrics,
            state.current?.id,
            LyricClock(state.position, state.sampledAt, state.duration, state.playbackRate, state.playing, state.remotePlayback, offset),
            readings,
            showRoman,
            showTranslation,
            follow,
            onManualScroll = { follow = false },
            theme = theme,
            sizePercent = if (compactLandscape) options.lyricsSize.coerceAtMost(115) else options.lyricsSize,
            animateSweep = options.lyricsAnimation,
            tapToSeek = options.lyricsTapToSeek,
            onSeek = { vm.seek((it - offset).coerceIn(0, state.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE)) },
            modifier = Modifier.weight(1f),
            compact = compactLandscape,
        )
        val openEditorAction = {
            val cur = state.current
            val raw = state.candidates.firstOrNull { it.key == state.selectedSource }?.raw
                ?.takeIf { it.trimStart().startsWith("[") || !it.trimStart().startsWith("{") }
            lrcDraft = raw ?: (cur?.let { tr -> sourceLyrics?.let { app.ytmdesk.android.lyrics.formatLrc(tr.title, tr.artist, it) } } ?: "")
            lrcEditorError = null
            lrcEditorOpen = true
        }
        val toggleOverlayAction = {
            if (!options.overlayEnabled && !android.provider.Settings.canDrawOverlays(context)) {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
                android.widget.Toast.makeText(context, strings("请先授予悬浮窗权限"), android.widget.Toast.LENGTH_SHORT).show()
            } else {
                vm.preferences.update { it.copy(overlayEnabled = !it.overlayEnabled) }
            }
        }
        if (sideBySide) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(showTranslation, onClick = { vm.preferences.update { it.copy(lyricsTranslation = !it.lyricsTranslation) } },
                    modifier = Modifier.height(30.dp), label = { Text("译", fontSize = 11.sp) })
                FilterChip(showRoman, onClick = { vm.preferences.update { it.copy(lyricsRomanization = !it.lyricsRomanization) } },
                    modifier = Modifier.height(30.dp), label = { Text("音", fontSize = 11.sp) })
                FilterChip(options.overlayEnabled, onClick = toggleOverlayAction,
                    modifier = Modifier.height(30.dp), label = { Text("悬浮", fontSize = 11.sp) })
                FilterChip(false, onClick = { manualSearch = true }, enabled = state.current != null,
                    modifier = Modifier.height(30.dp), label = { Text("搜词", fontSize = 11.sp) })
                FilterChip(false, onClick = openEditorAction, enabled = state.current != null,
                    modifier = Modifier.height(30.dp), label = { Text("编词", fontSize = 11.sp) })
                FilterChip(false, onClick = vm::retryMissingTranslation, enabled = sourceLyrics != null,
                    modifier = Modifier.height(30.dp), label = { Text("补译/音", fontSize = 11.sp) })
                FilterChip(false, onClick = vm::retryLyricsAndEnrichment, enabled = !state.lyricsLoading,
                    modifier = Modifier.height(30.dp), label = { Text("重试", fontSize = 11.sp) })
                FilterChip(false, onClick = { shareLyricsOpen = true }, enabled = lyrics?.lines?.isNotEmpty() == true,
                    modifier = Modifier.height(30.dp), label = { Text("词卡", fontSize = 11.sp) })
            }
        } else {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                FilterChip(showTranslation, onClick = { vm.preferences.update { it.copy(lyricsTranslation = !it.lyricsTranslation) } },
                    label = { Text("译", fontSize = 12.sp) })
                FilterChip(showRoman, onClick = { vm.preferences.update { it.copy(lyricsRomanization = !it.lyricsRomanization) } },
                    label = { Text("音", fontSize = 12.sp) })
                FilterChip(false, onClick = { manualSearch = true }, enabled = state.current != null,
                    label = { Text("搜词", fontSize = 12.sp) })
                FilterChip(false, onClick = openEditorAction, enabled = state.current != null,
                    label = { Text("编词", fontSize = 12.sp) })
                FilterChip(false, onClick = vm::retryMissingTranslation, enabled = sourceLyrics != null,
                    label = { Text("补译/音", fontSize = 12.sp) })
                FilterChip(false, onClick = vm::retryLyricsAndEnrichment, enabled = !state.lyricsLoading,
                    label = { Text("重试", fontSize = 12.sp) })
                FilterChip(false, onClick = { shareLyricsOpen = true }, enabled = lyrics?.lines?.isNotEmpty() == true,
                    label = { Text("词卡", fontSize = 12.sp) })
                FilterChip(options.overlayEnabled, onClick = toggleOverlayAction, label = { Text("悬浮歌词", fontSize = 12.sp) })
            }
            val controlShape = RoundedCornerShape(16.dp)
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
                .clip(controlShape).background(colors.surface).border(1.dp, colors.outlineVariant, controlShape)) {
                LinearProgressIndicator(progress = { (state.position.toDouble() / state.duration.coerceAtLeast(1)).coerceIn(0.0, 1.0).toFloat() },
                    modifier = Modifier.fillMaxWidth().height(2.dp), trackColor = colors.surfaceVariant)
                Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(time(state.position), fontSize = 11.sp, color = Muted)
                    TransportControls(state, devices, vm, compact = true)
                    Text(time(state.duration), fontSize = 11.sp, color = Muted)
                }
            }
        }
    }
    if (sourcesOpen) Dialog(onDismissRequest = { sourcesOpen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth(.94f).fillMaxHeight(.84f),
            shape = RoundedCornerShape(24.dp), color = colors.surface) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("选择歌词来源", Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleLarge)
            val byService = state.candidates.groupBy { it.service }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.remotePlayback) item {
                    TextButton(onClick = { sourcesOpen = false; desktopSources = true }) { Text("对照电脑和手机来源") }
                    if (state.desktopLyricsEnabled) TextButton(onClick = vm::usePhoneLyrics) { Text("改用手机歌词来源") }
                }
                item {
                    LyricSourceRow("自动选择 · 优先逐字 / 音节", state.selectedSource == null) {
                        if (vm.chooseSource(null)) { vm.usePhoneLyrics(); sourcesOpen = false } else selectionError = true
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { sourcesOpen = false; manualSearch = true }, enabled = state.current != null) { Text("手动搜索") }
                        TextButton(onClick = { sourcesOpen = false; sourceOrder = true }) { Text("来源顺序") }
                        TextButton(onClick = vm::retryLyrics, enabled = !state.lyricsLoading) { Text("刷新来源") }
                        TextButton(onClick = { importId = state.current?.id; sourcesOpen = false; importer.launch(arrayOf("*/*")) }) { Text("导入 LRC") }
                    }
                }
                if (selectionError) item { Text("该版本已不在当前歌曲的结果中，请重新选择。", color = MaterialTheme.colorScheme.error) }
                (listOf("Better Lyrics") + byService.keys + state.sourceStatus.keys).distinct().forEach { service ->
                    val candidates = byService[service].orEmpty()
                    item(key = "service:$service") {
                        val status = state.sourceStatus[service]
                        val summary = status ?: candidates.takeIf { it.isNotEmpty() }?.let { "可用 ${it.size} 个版本" }
                        RawText(listOfNotNull(service, summary).joinToString(" · ") { strings(it) },
                            Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Muted)
                        if (service == "Better Lyrics") TextButton(onClick = verifyBetter) { Text("验证 Better Lyrics") }
                    }
                    items(candidates, key = { it.key }) { candidate ->
                        val (name, details) = candidate.labelParts(strings::invoke)
                        val variantTag = candidate.key.substringAfter(':', "").takeIf { it.isNotBlank() && candidates.size > 1 }
                            ?.let { " #$it" }.orEmpty()
                        val pinTag = if (candidate.pinned) " · ${strings("已固定")}" else ""
                        LyricSourceRow("$name$variantTag", state.selectedSource == candidate.key, "$details$pinTag") {
                            if (vm.chooseSource(candidate.key)) { vm.usePhoneLyrics(); sourcesOpen = false } else selectionError = true
                        }
                    }
                }
                if (lyrics?.synced == true) item {
                    val seconds = "%+.1f".format(offset / 1000.0)
                    Text("当前版本校时 · $seconds 秒")
                    Row {
                        TextButton(onClick = { updateOffset(offset - 500) }) { Text("−0.5 秒") }
                        TextButton(onClick = { updateOffset(0) }, enabled = offset != 0) { Text("重置") }
                        TextButton(onClick = { updateOffset(offset + 500) }) { Text("+0.5 秒") }
                    }
                    val activeKey = state.selectedSource ?: state.candidates.firstOrNull { it.lyrics === sourceLyrics }?.key
                    if (activeKey?.startsWith("limusic:") == true) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                lrcScope.launch {
                                    val ok = vm.voteLimusicLyric(activeKey, "up")
                                    android.widget.Toast.makeText(context, strings(if (ok) "已好评当前 Limusic 歌词" else "提交失败"), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("👍 好评歌词") }
                            TextButton(onClick = {
                                lrcScope.launch {
                                    val ok = vm.reportLimusicLyric(activeKey, "timing_or_text_error")
                                    android.widget.Toast.makeText(context, strings(if (ok) "已反馈歌词问题" else "提交失败"), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("👎 纠错反馈") }
                        }
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("显示来源译文", Modifier.weight(1f))
                        Switch(showTranslation, { value -> vm.preferences.update { it.copy(lyricsTranslation = value) } })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("显示罗马音", Modifier.weight(1f))
                        Switch(showRoman, { value -> vm.preferences.update { it.copy(lyricsRomanization = value) } })
                    }
                }
            }
            HorizontalDivider()
            TextButton(onClick = { sourcesOpen = false }, modifier = Modifier.align(Alignment.End)) { Text("完成") }
        }
        }
    }
    if (desktopSources && state.remotePlayback && trackId != null) {
        val mobile = state.candidates.groupingBy { it.service }.eachCount().mapValues { "可用 ${it.value} 个版本" } + state.sourceStatus
        DesktopLyricsDialog(vm, trackId, mobile, state.lyricsLoading) { desktopSources = false; sourcesOpen = true }
    }
    if (manualSearch) state.current?.let { track ->
        ManualLyricDialog(track, vm) { manualSearch = false; sourcesOpen = true }
    }
    if (sourceOrder) LyricSourceOrderDialog(vm) { sourceOrder = false; sourcesOpen = true }
    if (shareLyricsOpen) state.current?.let { tr ->
        val lyr = lyrics
        if (lyr != null && lyr.lines.isNotEmpty()) {
            val activeIdx = if (lyr.synced) app.ytmdesk.android.lyrics.LrcParser.activeIndex(lyr.lines, state.position).coerceAtLeast(0) else 0
            ShareLyricsDialog(
                track = tr,
                lines = lyr.lines,
                initialIndex = activeIdx,
                theme = theme,
                onDismiss = { shareLyricsOpen = false },
            )
        }
    }
    if (lrcEditorOpen) state.current?.let { track ->
        var editorTab by remember { mutableStateOf(0) }
        data class BeatLine(val timeMs: Long?, val voice: String, val text: String)
        fun parseBeatLines(raw: String): List<BeatLine> {
            val regex = Regex("^\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?](.*)$")
            return raw.lines().filter { it.isNotBlank() && !it.trim().matches(Regex("^\\[(ti|ar|al|offset|by|re|ve):.*]$", RegexOption.IGNORE_CASE)) }
                .map { ln ->
                    val m = regex.matchEntire(ln.trim())
                    if (m != null) {
                        val ms = m.groupValues[1].toLong() * 60_000L + m.groupValues[2].toLong() * 1000L +
                            m.groupValues[3].padEnd(3, '0').take(3).toLong()
                        var body = m.groupValues[4].trim()
                        var voice = ""
                        when {
                            body.startsWith("v2:", ignoreCase = true) -> { voice = "v2"; body = body.substring(3).trim() }
                            body.startsWith("bg:", ignoreCase = true) -> { voice = "bg"; body = body.substring(3).trim() }
                        }
                        BeatLine(ms, voice, body)
                    } else {
                        BeatLine(null, "", ln.trim())
                    }
                }
        }
        fun buildLrcFromLines(items: List<BeatLine>): String = items.joinToString("\n") { item ->
            val ms = (item.timeMs ?: 0L).coerceAtLeast(0L)
            val stamp = "[%02d:%02d.%02d]".format(ms / 60_000, (ms % 60_000) / 1000, (ms % 1000) / 10)
            val prefix = if (item.voice.isNotBlank()) "${item.voice}:" else ""
            "$stamp$prefix${item.text}"
        }
        val beatLines = remember { mutableStateListOf<BeatLine>().apply { addAll(parseBeatLines(lrcDraft)) } }
        var focusIdx by remember { mutableIntStateOf(0) }

        Dialog(onDismissRequest = { lrcEditorOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier.widthIn(max = 580.dp).fillMaxWidth(.95f).fillMaxHeight(.88f),
                shape = RoundedCornerShape(24.dp),
                color = colors.surface,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RawText("${strings("歌词时间轴打轴编辑器")} · ${track.title}", fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = editorTab == 0, onClick = {
                            if (editorTab == 1) {
                                beatLines.clear()
                                beatLines.addAll(parseBeatLines(lrcDraft))
                                focusIdx = focusIdx.coerceIn(0, (beatLines.size - 1).coerceAtLeast(0))
                            }
                            editorTab = 0
                        }, label = { Text("敲击打轴 (Beat-Tap)") })
                        FilterChip(selected = editorTab == 1, onClick = {
                            if (editorTab == 0 && beatLines.isNotEmpty()) {
                                lrcDraft = buildLrcFromLines(beatLines)
                            }
                            editorTab = 1
                        }, label = { Text("LRC 源码编辑") })
                    }
                    if (editorTab == 0) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = vm::toggle) { Text(if (state.playing) "暂停播放" else "开始播放") }
                            Text(time(state.position), fontWeight = FontWeight.SemiBold, color = colors.primary)
                            Spacer(Modifier.weight(1f))
                            Button(
                                enabled = focusIdx in beatLines.indices,
                                onClick = {
                                    if (focusIdx in beatLines.indices) {
                                        beatLines[focusIdx] = beatLines[focusIdx].copy(timeMs = state.position)
                                        if (focusIdx + 1 < beatLines.size) focusIdx++
                                    }
                                },
                            ) { Text("敲击打轴 (Stamp)") }
                        }
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            itemsIndexed(beatLines) { idx, item ->
                                val focused = idx == focusIdx
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (focused) colors.primaryContainer else Color.Transparent)
                                        .clickable { focusIdx = idx }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val tLabel = item.timeMs?.let { "[%02d:%02d.%01d]".format(it / 60_000, (it % 60_000) / 1000, (it % 1000) / 100) } ?: "[未打轴]"
                                    Text(tLabel, fontSize = 11.sp, color = if (item.timeMs != null) colors.primary else Muted, modifier = Modifier.width(68.dp))
                                    RawText(item.text.ifBlank { "♪" }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                    TextButton(onClick = {
                                        val nextV = when (item.voice) { "" -> "v2"; "v2" -> "bg"; else -> "" }
                                        beatLines[idx] = item.copy(voice = nextV)
                                    }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text(when (item.voice) { "v2" -> "对唱"; "bg" -> "和声"; else -> "主唱" }, fontSize = 11.sp)
                                    }
                                    TextButton(onClick = {
                                        beatLines[idx] = item.copy(timeMs = ((item.timeMs ?: state.position) - 100L).coerceAtLeast(0L))
                                    }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("-0.1s", fontSize = 11.sp) }
                                    TextButton(onClick = {
                                        beatLines[idx] = item.copy(timeMs = (item.timeMs ?: state.position) + 100L)
                                    }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("+0.1s", fontSize = 11.sp) }
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = lrcDraft,
                            onValueChange = { lrcDraft = it; lrcEditorError = null },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            label = { Text("输入 [mm:ss.xx] 或 [mm:ss.xx]v2:/bg: 歌词") },
                        )
                    }
                    lrcEditorError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { lrcEditorOpen = false }) { Text("取消") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            val finalRaw = if (editorTab == 0 && beatLines.isNotEmpty()) buildLrcFromLines(beatLines) else lrcDraft
                            lrcScope.launch {
                                try {
                                    vm.saveEditedLyrics(track, finalRaw)
                                    lrcEditorOpen = false
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { lrcEditorError = e.message ?: "无法解析或保存该 LRC。" }
                            }
                        }) { Text("保存并固定") }
                    }
                }
            }
        }
    }
    if (diagOpen) {
        AlertDialog(
            onDismissRequest = { diagOpen = false },
            title = { Text("AI / 翻译诊断记录") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (translatorDiagnostics.isEmpty()) item { Text("暂无最近翻译诊断记录。", color = Muted) }
                    items(translatorDiagnostics.reversed()) { entry ->
                        val color = if (entry.ok) colors.primary else MaterialTheme.colorScheme.error
                        Column {
                            RawText("${entry.stage} · ${strings(if (entry.ok) "正常" else "异常")}", fontWeight = FontWeight.SemiBold, color = color, fontSize = 13.sp)
                            RawText(strings(entry.detail), color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { diagOpen = false; vm.retryMissingTranslation() }) { Text("补缺失译文") }
                    TextButton(onClick = { diagOpen = false }) { Text("关闭") }
                }
            },
        )
    }
}

@Composable
private fun DesktopLyricsDialog(vm: DeskViewModel, trackId: String, mobile: Map<String, String>,
    mobileLoading: Boolean, close: () -> Unit) {
    val strings = LocalDeskStrings.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    suspend fun load() {
        busy = true
        error = null
        try {
            report = vm.desktopSources(trackId)
            if (report?.optBoolean("pending") == true) report = vm.desktopSources(trackId, wait = true)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "无法获取电脑歌词来源，请检查连接或升级电脑版。" }
        finally { busy = false }
    }
    fun select(key: String?, change: Boolean) {
        scope.launch {
            busy = true
            error = null
            try { vm.selectDesktopLyrics(trackId, key, change); close() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "电脑未确认操作，请检查当前歌曲。" }
            finally { busy = false }
        }
    }
    LaunchedEffect(trackId) { load() }
    AlertDialog(onDismissRequest = close, title = { Text("对照歌词来源") }, text = {
        val rows = report?.optJSONArray("sources")
        val selected = report?.optString("selected").orEmpty()
        LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item {
                Text("手机", fontWeight = FontWeight.SemiBold)
                if (mobile.isEmpty()) Text(if (mobileLoading) "正在查询" else "暂无手机来源", color = Muted)
            }
            items(mobile.entries.toList(), key = { "phone:${it.key}" }) { (service, status) ->
                RawText("${strings(service)} · ${strings(status)}", color = Muted, fontSize = 13.sp)
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 5.dp))
                Text("电脑", fontWeight = FontWeight.SemiBold)
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
            if (report?.optBoolean("pending") == true) item { Text("电脑正在查询其他来源。", color = Muted) }
            else if (!busy && report != null && (rows?.length() ?: 0) == 0) item { Text("电脑暂未返回可用版本。", color = Muted) }
            if (report?.optBoolean("needsAuthorization") == true) item {
                Text("部分 Better Lyrics 来源需要在电脑端验证。", color = Muted)
            }
            if (report != null) {
                item { TextButton(enabled = !busy, onClick = { select(null, false) }) { Text("显示电脑正在使用的歌词") } }
                item {
                    LyricSourceRow("自动选择", selected.isEmpty()) { if (!busy) select(null, true) }
                }
            }
            items(rows?.length() ?: 0) { index ->
                val row = rows?.optJSONObject(index) ?: return@items
                val key = row.optString("key")
                val timing = when { row.optBoolean("wordSynced") -> "逐字 / 音节"
                    row.optBoolean("synced") -> "逐行同步"
                    else -> "文本" }
                val lines = row.optInt("lines").takeIf { it > 0 }?.let { " · ${strings("$it 行")}" }.orEmpty()
                LyricSourceRow(row.optString("name"), selected == key, "${strings(timing)}$lines") { if (!busy) select(key, true) }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("完成") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { scope.launch { load() } }) { Text("重试") } })
}

@Composable
private fun ManualLyricDialog(track: Track, vm: DeskViewModel, close: () -> Unit) {
    var title by remember(track.id) { mutableStateOf(lyricTitles(track.title).lastOrNull().orEmpty()) }
    var artist by remember(track.id) { mutableStateOf(cleanLyricArtist(track.artist)) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ManualLyricResults?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = close, title = { Text("手动搜索歌词") }, text = {
        LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(title, { title = it.take(250) }, label = { Text("歌名") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = !busy)
                OutlinedTextField(artist, { artist = it.take(180) }, label = { Text("歌手（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), enabled = !busy)
                TextButton(enabled = title.isNotBlank() && !busy, onClick = {
                    busy = true
                    error = null
                    result = null
                    scope.launch {
                        try { result = vm.searchLyrics(title.trim(), artist.trim()) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "搜索失败，请重试。" }
                        finally { busy = false }
                    }
                }) { Text("搜索 Unison 和 LRCLIB") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            result?.let { found ->
                if (found.entries.isEmpty()) item { Text("未找到版本，可只输入歌名再试。") }
                if (found.unavailable.isNotEmpty()) item {
                    Text("${found.unavailable.joinToString("、")} 暂时无法查询", color = Muted)
                }
                items(found.entries, key = { "${it.service}:${it.id}" }) { entry ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel)
                        .clickable(enabled = !busy) {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    if (vm.useSearchedLyrics(track.id, entry)) close()
                                    else error = "无法应用此版本，请重试。"
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { error = "歌词读取或保存失败，请重试。" }
                                finally { busy = false }
                            }
                        }.padding(12.dp)) {
                        Text(entry.title.ifBlank { "未命名版本" }, fontWeight = FontWeight.SemiBold)
                        if (entry.artist.isNotBlank()) Text(entry.artist, fontSize = 13.sp)
                        val details = listOfNotNull(entry.service, entry.timing, entry.duration?.let { time(it * 1000L) },
                            if (entry.videoId != null && entry.videoId != track.id) "其他视频版本" else null)
                        Text(details.joinToString(" · "), fontSize = 12.sp, color = Muted)
                    }
                }
            }
            item { NeteaseLinkSection(track, vm) }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("返回来源") } })
}

@Composable
private fun LyricSourceOrderDialog(vm: DeskViewModel, close: () -> Unit) {
    val order by vm.lyricSourceOrder.collectAsStateWithLifecycle()
    val strings = LocalDeskStrings.current
    AlertDialog(onDismissRequest = close, title = { Text("来源顺序") }, text = {
        LazyColumn(Modifier.heightIn(max = 430.dp)) {
            item { Text("自动选词先比较同步类型，再按此顺序选择同类型来源。") }
            itemsIndexed(order, key = { _, source -> source }) { index, name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    IconButton(onClick = { vm.moveLyricSource(name, -1) }, enabled = index > 0) {
                        Text("↑", Modifier.semantics { contentDescription = strings("上移 ${strings(name)}") })
                    }
                    IconButton(onClick = { vm.moveLyricSource(name, 1) }, enabled = index < order.lastIndex) {
                        Text("↓", Modifier.semantics { contentDescription = strings("下移 ${strings(name)}") })
                    }
                }
            }
        }
    }, dismissButton = { TextButton(onClick = vm::resetLyricSourceOrder) { Text("恢复默认") } },
        confirmButton = { TextButton(onClick = close) { Text("完成") } })
}

@Composable
private fun LyricSourceRow(label: String, selected: Boolean, details: String? = null, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel)
        .selectable(selected = selected, role = Role.RadioButton, onClick = select).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RadioButton(selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(label, color = if (selected) Accent else Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            details?.let { RawText(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
private fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TheaterModeOverlay(
    state: DeskState,
    devices: DevicesState,
    vm: DeskViewModel,
    theme: DeskTheme,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val strings = LocalDeskStrings.current
    val options by vm.preferences.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    BackHandler(enabled = true) { onClose() }
    var vinylStyle by remember { mutableStateOf(true) }
    var orientationLock by remember { mutableStateOf<Int?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        while (true) {
            clockText = fmt.format(java.util.Date())
            delay(15_000L)
        }
    }
    LaunchedEffect(orientationLock) {
        val activity = context as? androidx.activity.ComponentActivity
        if (activity != null) {
            activity.requestedOrientation = orientationLock
                ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    DisposableEffect(view) {
        val activity = context as? androidx.activity.ComponentActivity
        val window = activity?.window
        if (window != null) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val ctrl = androidx.core.view.WindowInsetsControllerCompat(window, view)
            ctrl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            if (window != null) {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                androidx.core.view.WindowInsetsControllerCompat(window, view).show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val sourceLyrics = if (state.desktopLyricsEnabled) state.desktopLyrics ?: state.lyrics else state.lyrics
    val translated by vm.translated.collectAsStateWithLifecycle()
    val generated = translated?.takeIf { !state.desktopLyricsEnabled && it.lyrics == sourceLyrics }
    val lyrics = remember(sourceLyrics, generated?.rows) {
        val rows = generated?.rows.orEmpty()
        if (rows.isEmpty()) sourceLyrics else sourceLyrics?.copy(lines = sourceLyrics.lines.mapIndexed { index, line ->
            if (line.translation.isNullOrBlank() && index in rows) line.copy(translation = rows[index]) else line
        })
    }
    val offsetSource = if (state.desktopLyricsEnabled && state.desktopLyrics != null) "desktop:${state.desktopLyricKey ?: lyrics?.source}"
        else state.selectedSource ?: state.candidates.firstOrNull { it.lyrics === sourceLyrics }?.key
        ?: state.activeLyricService ?: lyrics?.source.orEmpty()
    val offsetRev by vm.preferences.lyricOffsetUpdates.collectAsStateWithLifecycle()
    val offset = remember(track.id, offsetSource, offsetRev) { vm.preferences.lyricOffset(track.id, offsetSource) }
    val readings by vm.romanized.collectAsStateWithLifecycle()
    var follow by remember(track.id) { mutableStateOf(true) }
    LaunchedEffect(follow) {
        if (!follow) {
            delay(4_000L)
            follow = true
        }
    }
    val deskApp = context.applicationContext as DeskApplication
    DisposableEffect(deskApp) {
        deskApp.spectrumListeners.incrementAndGet()
        onDispose {
            if (deskApp.spectrumListeners.decrementAndGet() <= 0) {
                deskApp.spectrumBands.value = FloatArray(24)
            }
        }
    }
    val spectrumBands by deskApp.spectrumBands.collectAsStateWithLifecycle()

    val spin = rememberInfiniteTransition(label = "theaterVinyl")
    val spinAngle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = androidx.compose.animation.core.LinearEasing)),
        label = "theaterSpin",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0C12))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
            ) { controlsVisible = !controlsVisible },
    ) {
        DeskBackdrop(
            theme,
            track.artwork,
            state.playing,
            "blur",
            Modifier.matchParentSize(),
            ambientGlow = true,
            performanceMode = false,
        )
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            val landscape = maxWidth > maxHeight
            val compactLand = landscape && maxHeight < 480.dp
            val landArtSize = ((maxHeight - (if (controlsVisible) 128.dp else 44.dp)) * 0.56f).coerceIn(96.dp, 204.dp)
            Column(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(200)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = if (compactLand) 2.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RawText(clockText, color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.SemiBold, fontSize = if (compactLand) 13.sp else 14.sp)
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val chipMod = if (compactLand) Modifier.height(30.dp) else Modifier
                            FilterChip(
                                selected = follow,
                                onClick = { follow = true },
                                modifier = chipMod,
                                label = { Text("跟随", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = options.lyricsRomanization,
                                onClick = { vm.preferences.update { it.copy(lyricsRomanization = !it.lyricsRomanization) } },
                                modifier = chipMod,
                                label = { Text("音", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = options.lyricsTranslation,
                                onClick = { vm.preferences.update { it.copy(lyricsTranslation = !it.lyricsTranslation) } },
                                modifier = chipMod,
                                label = { Text("译", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = vinylStyle,
                                onClick = { vinylStyle = !vinylStyle },
                                modifier = chipMod,
                                label = { Text(if (vinylStyle) "黑胶唱片" else "专辑封面", fontSize = 12.sp) },
                            )
                            FilterChip(
                                selected = landscape,
                                onClick = {
                                    orientationLock = if (landscape) {
                                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    } else {
                                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                },
                                modifier = chipMod,
                                label = { Text(if (landscape) "竖屏" else "横屏", fontSize = 12.sp) },
                            )
                            FilledTonalButton(
                                onClick = onClose,
                                modifier = if (compactLand) Modifier.height(30.dp) else Modifier,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            ) { Text("退出剧院", fontSize = 12.sp) }
                        }
                    }
                }

                if (landscape) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (compactLand) 14.dp else 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = track,
                            modifier = Modifier.weight(if (compactLand) 0.34f else 0.38f),
                            transitionSpec = {
                                (fadeIn(tween(340, easing = FastOutSlowInEasing)) +
                                    scaleIn(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.92f))
                                    .togetherWith(fadeOut(tween(220)))
                            },
                            label = "theaterTrackLand",
                        ) { t ->
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(if (compactLand) 5.dp else 10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(landArtSize)
                                        .clip(if (vinylStyle) CircleShape else RoundedCornerShape(20.dp))
                                        .graphicsLayer { rotationZ = if (vinylStyle && state.playing) spinAngle else 0f }
                                        .border(if (vinylStyle) 5.dp else 1.dp, Color.White.copy(alpha = 0.22f), if (vinylStyle) CircleShape else RoundedCornerShape(20.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Cover(t, Modifier.fillMaxSize(), corner = if (vinylStyle) 100 else 20)
                                    if (vinylStyle) {
                                        Box(Modifier.size(landArtSize * 0.19f).clip(CircleShape).background(Color(0xFF121318)).border(2.dp, Color.White.copy(alpha = 0.28f), CircleShape))
                                    }
                                }
                                RawText(t.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (compactLand) 15.sp else 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                RawText(t.artist, color = Color.White.copy(alpha = 0.72f), fontSize = if (compactLand) 12.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TheaterSpectrumBars(
                                    bands = spectrumBands,
                                    playing = state.playing,
                                    remote = state.remotePlayback,
                                    accent = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.fillMaxWidth(0.86f).height(if (compactLand) 26.dp else 36.dp).padding(top = 2.dp),
                                )
                            }
                        }
                        Box(Modifier.weight(if (compactLand) 0.66f else 0.62f).fillMaxHeight()) {
                            TimedLyricList(
                                lyrics = lyrics,
                                trackId = track.id,
                                sample = LyricClock(state.position, state.sampledAt, state.duration, state.playbackRate, state.playing, state.remotePlayback, offset),
                                readings = readings,
                                showRoman = options.lyricsRomanization,
                                showTranslation = options.lyricsTranslation,
                                follow = follow,
                                onManualScroll = { follow = false },
                                theme = theme,
                                sizePercent = if (compactLand) options.lyricsSize.coerceAtMost(112) else (options.lyricsSize + 18).coerceAtMost(155),
                                animateSweep = options.lyricsAnimation,
                                tapToSeek = options.lyricsTapToSeek,
                                onSeek = { vm.seek((it - offset).coerceIn(0, state.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE)) },
                                modifier = Modifier.fillMaxSize(),
                                compact = compactLand,
                                centerActive = true,
                            )
                        }
                    }
                } else {
                    AnimatedContent(
                        targetState = track,
                        transitionSpec = {
                            (fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                                slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it / 6 })
                                .togetherWith(fadeOut(tween(200)))
                        },
                        label = "theaterTrackPort",
                    ) { t ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(if (vinylStyle) CircleShape else RoundedCornerShape(14.dp))
                                    .graphicsLayer { rotationZ = if (vinylStyle && state.playing) spinAngle else 0f }
                                    .border(if (vinylStyle) 4.dp else 1.dp, Color.White.copy(alpha = 0.25f), if (vinylStyle) CircleShape else RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Cover(t, Modifier.fillMaxSize(), corner = if (vinylStyle) 40 else 14)
                                if (vinylStyle) {
                                    Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFF121318)))
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                RawText(t.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                RawText(t.artist, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        TimedLyricList(
                            lyrics = lyrics,
                            trackId = track.id,
                            sample = LyricClock(state.position, state.sampledAt, state.duration, state.playbackRate, state.playing, state.remotePlayback, offset),
                            readings = readings,
                            showRoman = options.lyricsRomanization,
                            showTranslation = options.lyricsTranslation,
                            follow = follow,
                            onManualScroll = { follow = false },
                            theme = theme,
                            sizePercent = (options.lyricsSize + 14).coerceAtMost(155),
                            animateSweep = options.lyricsAnimation,
                            tapToSeek = options.lyricsTapToSeek,
                            onSeek = { vm.seek((it - offset).coerceIn(0, state.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE)) },
                            modifier = Modifier.fillMaxSize(),
                            centerActive = true,
                        )
                    }
                    TheaterSpectrumBars(
                        bands = spectrumBands,
                        playing = state.playing,
                        remote = state.remotePlayback,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().height(28.dp).padding(vertical = 2.dp),
                    )
                }

                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(200)),
                ) {
                    var dragPos by remember(track.id) { mutableStateOf<Float?>(null) }
                    val dur = state.duration.coerceAtLeast(1L)
                    val curPos = dragPos?.toLong() ?: state.position.coerceIn(0L, dur)
                    if (landscape) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RawText(time(curPos), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                            DeskSlider(
                                value = (curPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                                onValueChange = { dragPos = it * dur.toFloat() },
                                modifier = Modifier.weight(1f),
                                onValueChangeFinished = {
                                    dragPos?.toLong()?.let(vm::seek)
                                    dragPos = null
                                },
                            )
                            RawText(time(dur), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                            TransportControls(state, devices, vm, compact = true)
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RawText(time(curPos), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                                DeskSlider(
                                    value = (curPos.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                                    onValueChange = { dragPos = it * dur.toFloat() },
                                    modifier = Modifier.weight(1f),
                                    onValueChangeFinished = {
                                        dragPos?.toLong()?.let(vm::seek)
                                        dragPos = null
                                    },
                                )
                                RawText(time(dur), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                            }
                            TransportControls(state, devices, vm, compact = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TheaterSpectrumBars(
    bands: FloatArray,
    playing: Boolean,
    remote: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val fallbackPhase by rememberInfiniteTransition(label = "specFallback").animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1800, easing = androidx.compose.animation.core.LinearEasing)),
        label = "specPhase",
    )
    androidx.compose.foundation.Canvas(modifier) {
        val count = bands.size.coerceAtLeast(16)
        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val maxH = size.height
        val minH = (maxH * 0.12f).coerceAtLeast(3f)
        val hasLive = bands.any { it > 0.015f }
        for (i in 0 until count) {
            val raw = when {
                !playing -> 0.05f
                hasLive -> bands[i.coerceIn(0, bands.lastIndex)]
                remote -> {
                    // Soft organic rhythm animation when mirroring PC audio without local PCM
                    val wave1 = kotlin.math.sin(fallbackPhase + i * 0.48f) * 0.35f + 0.45f
                    val wave2 = kotlin.math.cos(fallbackPhase * 1.7f - i * 0.31f) * 0.22f
                    (wave1 + wave2).coerceIn(0.10f, 0.85f)
                }
                else -> 0.06f
            }
            val barH = (minH + (maxH - minH) * raw.coerceIn(0f, 1f)).coerceIn(minH, maxH)
            val x = i * (barWidth + gap)
            val y = maxH - barH
            val alpha = (0.38f + raw * 0.62f).coerceIn(0.35f, 1f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = alpha),
                        accent.copy(alpha = alpha * 0.88f),
                    ),
                    startY = y,
                    endY = maxH,
                ),
                topLeft = androidx.compose.ui.geometry.Offset(x, y),
                size = androidx.compose.ui.geometry.Size(barWidth, barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}
