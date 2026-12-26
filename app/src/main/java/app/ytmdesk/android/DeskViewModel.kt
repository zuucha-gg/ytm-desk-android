package app.ytmdesk.android

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.ytmdesk.android.catalog.Track
import app.ytmdesk.android.catalog.OriginalTitleResolver
import app.ytmdesk.android.catalog.AccountProfile
import app.ytmdesk.android.catalog.CommentsPage
import app.ytmdesk.android.catalog.CatalogPage
import app.ytmdesk.android.catalog.CatalogShelf
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.LibraryCategory
import app.ytmdesk.android.catalog.ExploreSection
import app.ytmdesk.android.catalog.SearchSection
import app.ytmdesk.android.catalog.SearchTopResult
import com.metrolist.innertubex.InnerTubeHttpException
import app.ytmdesk.android.playback.PlaybackService
import app.ytmdesk.android.playback.RemotePlaybackSnapshot
import app.ytmdesk.android.playback.SmartDownloads
import app.ytmdesk.android.playback.mediaItem
import app.ytmdesk.android.widget.DeskMediaWidgetProvider
import app.ytmdesk.android.widget.PlaylistWidgetProvider
import app.ytmdesk.android.widget.WidgetPlaylistEntry
import app.ytmdesk.android.widget.WidgetStateStore
import app.ytmdesk.android.widget.WidgetTrackSnapshot
import kotlinx.coroutines.*
import app.ytmdesk.android.connect.LibrarySync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import app.ytmdesk.android.lyrics.romanize
import app.ytmdesk.android.lyrics.romanizeWithOnlineFallback
import app.ytmdesk.android.ui.FloatingOverlayService
import app.ytmdesk.android.ui.FloatingSnapshot
import app.ytmdesk.android.lyrics.Lyrics
import app.ytmdesk.android.lyrics.LyricsTranslation
import app.ytmdesk.android.lyrics.LyricsRepository
import app.ytmdesk.android.lyrics.DesktopCacheSync
import app.ytmdesk.android.lyrics.LyricsCandidate
import app.ytmdesk.android.lyrics.mergeDiscoveredLyrics
import app.ytmdesk.android.lyrics.LyricLibraryEntry
import app.ytmdesk.android.lyrics.ManualLyric
import app.ytmdesk.android.lyrics.ManualLyricResults
import app.ytmdesk.android.connect.*
import org.json.JSONObject
import app.ytmdesk.android.account.SavedAccountSlot
import app.ytmdesk.android.account.SessionStore
import android.util.Base64
import app.ytmdesk.android.core.readLimited
import app.ytmdesk.android.core.Diagnostics

data class DeskState(
    val tracks: List<Track> = emptyList(), val queue: List<Track> = emptyList(),
    val index: Int = -1, val loading: Boolean = false, val playing: Boolean = false,
    val buffering: Boolean = false, val position: Long = 0, val duration: Long = 0,
    val sampledAt: Long = 0, val playbackRate: Double = 1.0, val remotePlayback: Boolean = false,
    val error: String? = null, val playbackError: String? = null, val resolvingAudio: Boolean = false,
    val ready: Boolean = false, val shuffle: Boolean = false, val repeat: Int = 0,
    val lyrics: Lyrics? = null, val lyricsLoading: Boolean = false, val lyricsError: String? = null,
    val volume: Float = 1f,
    val recent: List<Track> = emptyList(),
    val downloads: List<Track> = emptyList(), val downloading: String? = null, val offlineNotice: String? = null,
    val candidates: List<LyricsCandidate> = emptyList(), val sourceStatus: Map<String, String> = emptyMap(), val selectedSource: String? = null,
    val activeLyricService: String? = null,
    val nextLyricTrack: Track? = null,
    val desktopLyrics: Lyrics? = null,
    val desktopLyricsEnabled: Boolean = false,
    val desktopLyricKey: String? = null,
    val desktopLyricRevision: Long = -1,
    val remoteQuality: app.ytmdesk.android.playback.AudioQuality? = null,
    val isOnline: Boolean = true,
    val manualOfflineMode: Boolean = false,
    val networkQuality: app.ytmdesk.android.core.NetworkQuality = app.ytmdesk.android.core.NetworkQuality.GOOD,
    val batchDownloadDone: Int = 0,
    val batchDownloadTotal: Int = 0,
) {
    val isOffline: Boolean get() = !isOnline || manualOfflineMode
    val isWeakNetwork: Boolean get() = !isOffline && networkQuality == app.ytmdesk.android.core.NetworkQuality.POOR
    val current get() = queue.getOrNull(index)
    val playbackMessage get() = playbackError ?: if (!buffering) null else
        if (resolvingAudio) "正在获取音源…" else "正在缓冲音频…"
}

data class DevicesState(val hosts: List<DesktopHost> = emptyList(), val connected: DesktopHost? = null,
    val busy: Boolean = false, val code: String? = null, val error: String? = null,
    val connectionWarning: String? = null, val queue: List<RemoteQueueEntry> = emptyList(),
    val selectingTrack: Boolean = false, val pairedHosts: Set<String> = emptySet())

internal data class DesktopLyricsSyncState(
    val running: Boolean = false,
    val message: String = "",
)

internal data class SearchMeta(
    val topResult: SearchTopResult? = null,
    val didYouMean: String? = null,
    val continuation: String? = null,
    val loadingMore: Boolean = false,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DeskViewModel(app: Application) : AndroidViewModel(app) {
    private val desk = app as DeskApplication
    private val gateway = desk.gateway
    private val offline = desk.offline
    internal val equalizer = desk.equalizer
    internal val musicHaptics = desk.musicHaptics
    internal val preferences = desk.preferences
    internal val quality = desk.quality
    internal val listening = desk.listening
    internal val presenceStatus = desk.presence.status
    internal val discordAuthorization = desk.discordAuthorization
    internal val translator = desk.translator
    internal val translated = MutableStateFlow<LyricsTranslation?>(null)
    internal val romanized = MutableStateFlow<Map<Int, String>>(emptyMap())
    private val translationRetryNonce = MutableStateFlow(0)
    private val accountProfileMutable = MutableStateFlow(AccountProfile())
    internal val accountProfile = accountProfileMutable.asStateFlow()
    private val savedAccountsMutable = MutableStateFlow<List<SavedAccountSlot>>(emptyList())
    internal val savedAccounts = savedAccountsMutable.asStateFlow()
    private val activeAccountIdMutable = MutableStateFlow<String?>(null)
    internal val activeAccountId = activeAccountIdMutable.asStateFlow()
    private val mvVideoUrlMutable = MutableStateFlow<Pair<String, String>?>(null)
    internal val mvVideoUrl = mvVideoUrlMutable.asStateFlow()
    private val catalogCollectionsMutable = MutableStateFlow(emptyList<MusicCollection>())
    internal val catalogCollections = catalogCollectionsMutable.asStateFlow()
    private val homeFeedMutable = MutableStateFlow<CatalogPage?>(null)
    internal val homeFeed = homeFeedMutable.asStateFlow()
    private val homeRecapsMutable = MutableStateFlow(emptyList<MusicCollection>())
    internal val homeRecaps = homeRecapsMutable.asStateFlow()
    private val searchMetaMutable = MutableStateFlow(SearchMeta())
    internal val searchMeta = searchMetaMutable.asStateFlow()
    private var lastSearchQuery: String = ""
    private var lastSearchSection: SearchSection = SearchSection.All
    internal suspend fun searchSuggestions(query: String) = gateway.searchSuggestions(query)
    internal suspend fun searchSuggestionsRich(query: String) = gateway.searchSuggestionsRich(query)
    internal suspend fun explore(section: ExploreSection, token: String?) = gateway.explore(section, token)
    internal val librarySignedIn get() = gateway.signedIn
    private val signedInMutable = MutableStateFlow(gateway.signedIn)
    internal val signedInState = signedInMutable.asStateFlow()
    private var announceLoginOnNextProfile = false
    internal val externalDownloadsAvailable get() = offline.supportsExternalStorage()
    internal val localTracks = desk.localMusic.tracks
    internal val offlineToast = desk.offlineToast
    internal fun resolveCoverUri(trackId: String, remoteUrl: String): String = desk.resolveCoverUri(trackId, remoteUrl)
    internal fun setManualOfflineMode(enabled: Boolean) {
        preferences.update { it.copy(offlineMode = enabled) }
    }
    private val connectivityManager = app.getSystemService(android.net.ConnectivityManager::class.java)
    private var networkCallbackRegistered = false
    private fun refreshOnlineState() {
        val cm = connectivityManager
        val active = cm?.activeNetwork
        val caps = if (active != null) cm.getNetworkCapabilities(active) else null
        val hasInternet = if (cm == null) true else caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = if (cm == null) true else caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val downstreamKbps = caps?.linkDownstreamBandwidthKbps ?: 0
        val quality = desk.networkTracker.updateConnectivity(hasInternet, validated, downstreamKbps)
        desk.isOnline.value = hasInternet
        desk.networkQuality.value = quality
        mutable.update {
            if (it.isOnline == hasInternet && it.networkQuality == quality) it
            else it.copy(isOnline = hasInternet, networkQuality = quality)
        }
    }
    private val networkCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = refreshOnlineState()
        override fun onLost(network: android.net.Network) = refreshOnlineState()
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) = refreshOnlineState()
        override fun onUnavailable() = refreshOnlineState()
    }
    internal fun hasLocalMusicPermission() = desk.localMusic.hasAudioPermission()
    internal suspend fun scanLocalMusic() = desk.localMusic.scan()
    internal fun addLocalMusicFolder(uri: String) {
        preferences.update { it.copy(localMusicFolders = it.localMusicFolders + uri) }
    }
    internal fun removeLocalMusicFolder(uri: String) {
        preferences.update { it.copy(localMusicFolders = it.localMusicFolders - uri) }
    }
    internal suspend fun detailedRecap() = desk.localRecap.detailed()
    internal fun storageBreakdown() = offline.storageBreakdown()
    internal suspend fun clearAudioCache() = offline.clearAllAudio()
    internal suspend fun clearLyricsCache() = offline.clearLyricsCache()
    internal suspend fun clearImageCache() = offline.clearImageCache()
    internal suspend fun localRecap(quarter: Boolean) = desk.localRecap.summary(quarter)
    internal suspend fun libraryPage(category: LibraryCategory, token: String?): CatalogPage {
        if (category == LibraryCategory.Local) {
            return CatalogPage(tracks = desk.localMusic.scan(), collections = emptyList(), continuation = null)
        }
        suspend fun snapshotFallback(): CatalogPage? {
            if (token != null) return null
            val snap = desk.offlineLibrarySnapshot.read()
            return when (category) {
                LibraryCategory.Playlists -> if (snap.playlists.isNotEmpty()) {
                    CatalogPage(tracks = emptyList(), collections = snap.playlists, continuation = null)
                } else null
                LibraryCategory.Songs -> if (snap.likedTracks.isNotEmpty()) {
                    CatalogPage(tracks = snap.likedTracks, collections = emptyList(), continuation = null)
                } else null
                LibraryCategory.Albums -> {
                    val albums = snap.playlists.filter { it.isAlbum }
                    if (albums.isNotEmpty()) CatalogPage(tracks = emptyList(), collections = albums, continuation = null) else null
                }
                else -> null
            }
        }
        if (state.value.isOffline) {
            return snapshotFallback() ?: CatalogPage(tracks = emptyList(), collections = emptyList(), continuation = null)
        }
        val started = System.nanoTime()
        val page = try {
            gateway.library(category, token).also {
                desk.reportNetworkSuccess((System.nanoTime() - started) / 1_000_000)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (app.ytmdesk.android.core.NetworkQualityTracker.isTransientNetworkError(error)) {
                desk.reportNetworkFailure()
            }
            snapshotFallback()?.let { return it }
            throw error
        }
        if (token == null) {
            if (category == LibraryCategory.Playlists && page.collections.isNotEmpty()) {
                viewModelScope.launch { desk.offlineLibrarySnapshot.savePlaylists(page.collections) }
            } else if (category == LibraryCategory.Songs && page.tracks.isNotEmpty()) {
                viewModelScope.launch { desk.offlineLibrarySnapshot.saveLikedTracks(page.tracks) }
            }
        }
        if (category == LibraryCategory.Playlists) rememberHomeRecaps(page)
        if (category == LibraryCategory.Recap && token == null && page.collections.isEmpty() &&
            homeRecapsMutable.value.isEmpty()
        ) {
            try {
                withTimeoutOrNull(5_000) { gateway.library(LibraryCategory.Playlists, null) }
                    ?.let(::rememberHomeRecaps)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { Diagnostics.record("catalog.recap.saved_failed", error) }
        }
        return page
    }
    internal suspend fun collectionPage(item: MusicCollection, token: String?): CatalogPage {
        suspend fun snapshotFallback(): CatalogPage? {
            if (token != null) return null
            val snap = desk.offlineLibrarySnapshot.read()
            val tracks = snap.collectionTracks[item.key]
                ?: if (item.id == "VLLM") snap.likedTracks else null
            return tracks?.takeIf { it.isNotEmpty() }?.let {
                CatalogPage(tracks = it, collections = emptyList(), continuation = null)
            }
        }
        if (state.value.isOffline) {
            return snapshotFallback() ?: CatalogPage(tracks = emptyList(), collections = emptyList(), continuation = null)
        }
        val started = System.nanoTime()
        val page = try {
            gateway.collection(item, token).also {
                desk.reportNetworkSuccess((System.nanoTime() - started) / 1_000_000)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (app.ytmdesk.android.core.NetworkQualityTracker.isTransientNetworkError(error)) {
                desk.reportNetworkFailure()
            }
            snapshotFallback()?.let { return it }
            throw error
        }
        val mapped = page.copy(
            tracks = page.tracks.map { OriginalTitleResolver.applyCached(desk, it) },
            shelves = page.shelves.map { sh ->
                sh.copy(tracks = sh.tracks.map { OriginalTitleResolver.applyCached(desk, it) })
            },
        )
        if (token == null && mapped.tracks.isNotEmpty()) {
            viewModelScope.launch { desk.offlineLibrarySnapshot.saveCollectionTracks(item.key, mapped.tracks) }
        }
        return mapped
    }

    private var artistResolveJob: Job? = null
    internal fun openArtistPage(artistName: String, videoId: String? = null, onResolved: (MusicCollection) -> Unit) {
        artistResolveJob?.cancel()
        artistResolveJob = viewModelScope.launch {
            try {
                val col = withContext(Dispatchers.IO) { gateway.resolveArtistCollection(artistName, videoId) }
                if (col != null) onResolved(col)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("catalog.artist_resolve.failed", e)
            }
        }
    }
    internal suspend fun createPlaylist(title: String) = gateway.createCollection(title)
    internal suspend fun renamePlaylist(item: MusicCollection, title: String) = gateway.renameCollection(item, title)
    internal suspend fun removePlaylistTrack(item: MusicCollection, track: Track, entryId: String) =
        gateway.removeCollectionTrack(item, track, entryId)
    internal suspend fun movePlaylistTrack(item: MusicCollection, entryId: String, successorId: String?) =
        gateway.moveCollectionTrack(item, entryId, successorId)
    internal suspend fun addCurrentToPlaylist(item: MusicCollection) =
        gateway.addToCollection(item, checkNotNull(state.value.current))
    internal suspend fun addTrackToPlaylist(item: MusicCollection, track: Track) =
        gateway.addToCollection(item, track)
    internal suspend fun editableAccountPlaylists(): List<MusicCollection> =
        withContext(Dispatchers.IO) {
            gateway.library(LibraryCategory.Playlists, null).collections.filter {
                it.id.startsWith("VL") && it.id !in setOf("VLLM", "VLSE") && !it.id.startsWith("VLRD")
            }
        }
    private val lyricsRepository = LyricsRepository(app)
    internal data class BatchLyricsResult(val imported: Int, val unmatched: List<String>, val invalid: Int,
        val protected: Int, val duplicates: Int, val stopped: Boolean)

    internal suspend fun lyricLibrary(): List<LyricLibraryEntry> {
        val current = state.value
        return lyricsRepository.library((current.queue + current.recent + current.downloads + current.tracks).distinctBy { it.id })
    }

    internal suspend fun exportLrcText(entry: LyricLibraryEntry): String = lyricsRepository.exportLrc(entry)

    internal suspend fun exportSavedLyric(entry: LyricLibraryEntry, uri: android.net.Uri) {
        val content = lyricsRepository.exportLrc(entry)
        withContext(Dispatchers.IO) {
            checkNotNull(desk.contentResolver.openOutputStream(uri, "wt")).use { it.write(content.toByteArray(Charsets.UTF_8)) }
        }
    }

    internal suspend fun removeSavedLyric(entry: LyricLibraryEntry): Boolean {
        if (state.value.current?.id == entry.id) lyricsJob?.cancelAndJoin()
        val removed = lyricsRepository.removeLibraryEntry(entry)
        if (removed && warmed?.trackId == entry.id) warmed = null
        state.value.current?.takeIf { it.id == entry.id }?.let { track ->
            if (removed) {
                val candidateRemoved = if (entry.desktop) "pc-cache:${entry.fileName.substringBeforeLast('.')}" else state.value.selectedSource
                mutable.update { current ->
                    val remaining = current.candidates.filterNot { it.key == candidateRemoved }
                    val cleared = current.selectedSource == candidateRemoved || current.activeLyricService == "电脑缓存" && entry.desktop
                    current.copy(candidates = remaining,
                        selectedSource = current.selectedSource.takeUnless { cleared },
                        lyrics = current.lyrics.takeUnless { cleared },
                        activeLyricService = current.activeLyricService.takeUnless { cleared })
                }
            }
            startLyrics(track, saveResult = !removed)
        }
        return removed
    }

    internal suspend fun importLyricBatch(uris: List<android.net.Uri>, library: List<LyricLibraryEntry>,
        stopped: () -> Boolean, progress: suspend (Int, Int) -> Unit): BatchLyricsResult {
        val snapshot = state.value
        val tracks = (snapshot.queue + snapshot.recent + snapshot.downloads + snapshot.tracks +
            library.map { Track(it.id, it.title, it.artist) }).distinctBy { it.id }
        val byId = tracks.associateBy { it.id }
        fun normalize(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
            .trim().replace(Regex("\\s+"), " ").lowercase(java.util.Locale.ROOT)
        val byName = tracks.flatMap { track ->
            listOf(track.title, "${track.artist} - ${track.title}", "${track.title} - ${track.artist}")
                .map { normalize(it) to track }
        }.groupBy({ it.first }, { it.second })
        var imported = 0
        val unmatched = mutableListOf<String>()
        var invalid = 0
        var protected = 0
        val files = uris.distinct()
        var duplicates = uris.size - files.size
        var didStop = false
        val importedIds = withContext(Dispatchers.IO) {
            val resolver = desk.contentResolver
            val ids = mutableSetOf<String>()
            val seen = mutableSetOf<String>()
            progress(0, files.size)
            for ((index, uri) in files.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (stopped()) { didStop = true; break }
                try {
                    val filename = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }.orEmpty()
                    if (!filename.endsWith(".lrc", ignoreCase = true)) { invalid++; continue }
                    val name = filename.substringBeforeLast('.')
                    val track = byId[name] ?: byName[normalize(name)]?.distinctBy { it.id }?.singleOrNull()
                    if (track == null) { unmatched += filename; continue }
                    if (track.id in seen) { duplicates++; continue }
                    val raw = requireNotNull(resolver.openInputStream(uri)).use { it.readLimited(2_000_000) }.toString(Charsets.UTF_8)
                    require('\uFFFD' !in raw && app.ytmdesk.android.lyrics.LrcParser.parse(raw, "").lines.any { it.text.isNotBlank() })
                    when (lyricsRepository.importBatchEntry(track, raw)) {
                        LyricsRepository.BatchSave.SAVED -> { imported++; ids += track.id }
                        LyricsRepository.BatchSave.DUPLICATE -> duplicates++
                        LyricsRepository.BatchSave.PINNED -> protected++
                    }
                    seen += track.id
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) { invalid++ }
                finally { progress(index + 1, files.size) }
            }
            ids
        }
        if (warmed?.trackId in importedIds) warmed = null
        state.value.current?.takeIf { it.id in importedIds }?.let { track ->
            mutable.update { it.copy(selectedSource = "saved", candidates = emptyList()) }
            startLyrics(track)
        }
        return BatchLyricsResult(imported, unmatched, invalid, protected, duplicates, didStop)
    }
    internal val lyricSourceOrder = lyricsRepository.sourceOrder
    internal val disabledLyricSources = lyricsRepository.disabledSources
    internal fun setLyricSourceEnabled(name: String, enabled: Boolean) {
        lyricsRepository.setSourceEnabled(name, enabled)
        if (!enabled) mutable.update { current ->
            if (current.selectedSource == null && current.activeLyricService == name) {
                current.copy(lyrics = null, activeLyricService = null)
            } else current
        }
        retryLyrics()
    }
    private val secrets = SessionStore(app)
    private val recents = desk.recents
    private val mutable = MutableStateFlow(DeskState())
    val state = mutable.asStateFlow()
    private val devicesMutable = MutableStateFlow(DevicesState())
    val devices = devicesMutable.asStateFlow()
    private val connectServer = ConnectServer(app, viewModelScope, object : ConnectServerHandler {
        override suspend fun execute(action: String, id: String?, value: Long?, context: String?): JSONObject =
            executeHostCommand(action, id, value, context)
    })
    val connectHost = connectServer.state
    private val listenTogetherController = ListenTogetherController(viewModelScope)
    val listenTogether = listenTogetherController.state
    private var suppressLtHostUntil = 0L
    private var binding: DesktopBinding? = null
    private var remoteWatch: Job? = null
    private var desktopLyricsSyncJob: Job? = null
    private var desktopLyricsSyncGeneration = 0
    private var automaticLyricsSync = false
    private val desktopLyricsSyncMutable = MutableStateFlow(DesktopLyricsSyncState())
    internal val desktopLyricsSync = desktopLyricsSyncMutable.asStateFlow()
    private var pairingJob: Job? = null
    private var remoteActionJob: Job? = null
    private var remoteQueueJob: Job? = null
    private data class RemoteAction(val action: String, val id: String?, val value: Long?) {
        val selectsTrack get() = action == "play-track" || action == "queue-play"
    }
    private var queuedRemoteTrack: RemoteAction? = null
    private var remoteGeneration = 0
    private val foregroundFlow = MutableStateFlow(false)
    private val foreground: Boolean get() = foregroundFlow.value
    private var observedCookie = gateway.api.cookie
    private var autoDownloadLikedChecked = false
    private val lanHubPrefs = app.getSharedPreferences("lan-hub-v1", android.content.Context.MODE_PRIVATE)
    private val lanHandoffMutable = MutableStateFlow<app.ytmdesk.android.connect.PcHandoffInfo?>(null)
    internal val lanHandoff = lanHandoffMutable.asStateFlow()
    private var dismissedHandoffSongId = ""
    private val pcKaraokeActiveMutable = MutableStateFlow(false)
    internal val pcKaraokeActive = pcKaraokeActiveMutable.asStateFlow()
    private val pcKaraokeVocalMixMutable = MutableStateFlow(0f)
    internal val pcKaraokeVocalMix = pcKaraokeVocalMixMutable.asStateFlow()
    private val lanSyncMessageMutable = MutableStateFlow("")
    internal val lanSyncMessage = lanSyncMessageMutable.asStateFlow()
    private var lastAutoSyncAtMs = 0L
    private var lanPollJob: Job? = null

    fun hasKnownPcHost(): Boolean = resolvePcIp() != null

    private fun resolvePcIp(): String? {
        val raw = devicesMutable.value.connected?.address
            ?: devicesMutable.value.hosts.firstOrNull()?.address
            ?: lanHubPrefs.getString("lastPcIp", null)
        val ip = raw?.let { app.ytmdesk.android.connect.LanHubClient.extractHostIp(it) }?.takeIf { it.isNotBlank() }
        if (ip != null && ip != lanHubPrefs.getString("lastPcIp", null)) {
            lanHubPrefs.edit().putString("lastPcIp", ip).apply()
        }
        return ip
    }

    private fun startLanHubPolling() {
        if (lanPollJob?.isActive == true) return
        lanPollJob = viewModelScope.launch {
            while (foregroundFlow.value) {
                val ip = resolvePcIp()
                if (ip != null && !isRemote()) {
                    val info = app.ytmdesk.android.connect.LanHubClient.fetchHandoff(ip)
                    if (info != null && info.songId.isNotBlank() && info.songId != dismissedHandoffSongId) {
                        val cur = state.value.current
                        val sameLocal = cur?.id == info.songId
                        if (cur == null && controller != null) {
                            // Auto-preload PC's current song & queue (paused) into empty phone player bar
                            val qTracks = info.queue.map {
                                Track(it.id, it.title.ifBlank { it.id }, it.artist, it.artwork.ifBlank { "https://i.ytimg.com/vi/${it.id}/hqdefault.jpg" })
                            }.ifEmpty {
                                listOf(Track(info.songId, info.title.ifBlank { "PC Track" }, info.artist, info.artwork.ifBlank { "https://i.ytimg.com/vi/${info.songId}/hqdefault.jpg" }))
                            }
                            val idx = qTracks.indexOfFirst { it.id == info.songId }.coerceAtLeast(0)
                            withContext(Dispatchers.Main) {
                                controller?.setMediaItems(qTracks.map { it.mediaItem() }, idx, info.positionMs)
                                controller?.prepare()
                                controller?.pause()
                            }
                            lanHandoffMutable.value = if (info.playing) info else null
                        } else {
                            lanHandoffMutable.value = if (sameLocal && state.value.playing) null else info
                        }
                    } else {
                        lanHandoffMutable.value = null
                    }
                    val now = System.currentTimeMillis()
                    if (info != null && now - lastAutoSyncAtMs > 20_000L) {
                        lastAutoSyncAtMs = now
                        launch { performLanSync(ip, silent = true) }
                    }
                } else {
                    lanHandoffMutable.value = null
                }
                delay(6_000L)
            }
        }
    }

    fun dismissLanHandoff() {
        dismissedHandoffSongId = lanHandoffMutable.value?.songId.orEmpty()
        lanHandoffMutable.value = null
    }

    fun handoffFromPc() {
        val info = lanHandoffMutable.value ?: return
        val player = controller ?: return
        val qTracks = info.queue.map {
            Track(it.id, it.title.ifBlank { it.id }, it.artist, it.artwork.ifBlank { "https://i.ytimg.com/vi/${it.id}/hqdefault.jpg" })
        }.ifEmpty {
            listOf(Track(info.songId, info.title.ifBlank { "PC Track" }, info.artist, info.artwork.ifBlank { "https://i.ytimg.com/vi/${info.songId}/hqdefault.jpg" }))
        }
        val idx = qTracks.indexOfFirst { it.id == info.songId }.coerceAtLeast(0)
        val track = qTracks[idx]
        lanHandoffMutable.value = null
        pcKaraokeActiveMutable.value = false
        player.setMediaItems(qTracks.map { it.mediaItem() }, idx, info.positionMs)
        player.prepare()
        player.play()
        mutable.update { it.copy(offlineNotice = "已接力电脑播放：${track.title}") }
    }

    fun listenPcAsWirelessHeadphone() {
        val info = lanHandoffMutable.value ?: return
        val player = controller ?: return
        val streamUrl = app.ytmdesk.android.connect.LanHubClient.wirelessAudioUrl(info.hostIp, info.songId)
        val item = androidx.media3.common.MediaItem.Builder()
            .setMediaId(info.songId)
            .setUri(streamUrl)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(info.title.ifBlank { "PC Wireless Audio" })
                    .setArtist("${info.artist} · PC 无线音频".trim())
                    .setArtworkUri(info.artwork.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        lanHandoffMutable.value = null
        pcKaraokeActiveMutable.value = false
        player.setMediaItems(listOf(item), 0, info.positionMs)
        player.prepare()
        player.play()
        mutable.update { it.copy(offlineNotice = "正在通过局域网无线收听电脑音频") }
    }

    fun togglePcGpuKaraoke() {
        val player = controller ?: return
        val track = state.value.current ?: return
        if (isRemote() || track.id.startsWith("local:")) return
        val ip = resolvePcIp()
        if (ip == null) {
            mutable.update { it.copy(offlineNotice = "请先在「设备」页连接或发现同局域网电脑") }
            return
        }
        val nextActive = !pcKaraokeActiveMutable.value
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        if (!nextActive) {
            pcKaraokeActiveMutable.value = false
            val idx = player.currentMediaItemIndex.coerceAtLeast(0)
            player.replaceMediaItem(idx, track.mediaItem())
            player.seekTo(idx, pos)
            player.prepare()
            if (wasPlaying) player.play()
            mutable.update { it.copy(offlineNotice = "已切回手机原唱音轨") }
            return
        }
        applyPcGpuKaraokeStream(player, track, ip, pcKaraokeVocalMixMutable.value, pos, wasPlaying)
    }

    fun setPcKaraokeVocalMix(ratio: Float) {
        val clamped = ratio.coerceIn(0f, 1f)
        pcKaraokeVocalMixMutable.value = clamped
        if (!pcKaraokeActiveMutable.value) return
        val player = controller ?: return
        val track = state.value.current ?: return
        val ip = resolvePcIp() ?: return
        applyPcGpuKaraokeStream(player, track, ip, clamped, player.currentPosition.coerceAtLeast(0L), player.playWhenReady)
    }

    private fun applyPcGpuKaraokeStream(
        player: MediaController,
        track: Track,
        ip: String,
        vocalMix: Float,
        pos: Long,
        wasPlaying: Boolean,
    ) {
        val url = app.ytmdesk.android.connect.LanHubClient.karaokeStreamUrl(ip, track.id, vocalMix)
        val item = androidx.media3.common.MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(url)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setArtworkUri(track.artwork.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        val idx = player.currentMediaItemIndex.coerceAtLeast(0)
        pcKaraokeActiveMutable.value = true
        player.replaceMediaItem(idx, item)
        player.seekTo(idx, pos)
        player.prepare()
        if (wasPlaying) player.play()
        val pct = (vocalMix * 100f).toInt()
        mutable.update {
            it.copy(
                offlineNotice = if (pct == 0) "已启用 PC 独显 AI 纯伴奏（局域网推流）"
                else "已启用 PC 独显 AI 伴奏 · 导唱 ${pct}%",
            )
        }
    }

    fun syncWithPcLan() {
        val ip = resolvePcIp()
        if (ip == null) {
            lanSyncMessageMutable.value = "未发现局域网电脑，请先在同 Wi-Fi 下扫描设备"
            return
        }
        viewModelScope.launch { performLanSync(ip, silent = false) }
    }

    private suspend fun performLanSync(ip: String, silent: Boolean) {
        if (!silent) lanSyncMessageMutable.value = "正在与电脑双向合并置顶、屏蔽歌手与歌词校准…"
        val opts = preferences.state.value
        val cur = state.value
        val curTrack = cur.current?.takeIf { it.id.matches(Regex("[A-Za-z0-9_-]{11}")) }
        val localPlayback = curTrack?.let { tr ->
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val posMs = if (cur.playing && cur.sampledAt > 0L) {
                (cur.position + ((nowMs - cur.sampledAt) * cur.playbackRate).toLong()).coerceAtLeast(0L)
            } else cur.position.coerceAtLeast(0L)
            app.ytmdesk.android.connect.LastPlaybackSync(
                songId = tr.id,
                title = tr.title,
                artist = tr.artist,
                artwork = tr.artwork,
                positionMs = posMs,
                durationMs = cur.duration.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis() / 1000L,
                deviceName = "android",
                queue = cur.queue.filter { it.id.matches(Regex("[A-Za-z0-9_-]{11}")) }.take(100).map {
                    app.ytmdesk.android.connect.SyncTrackInfo(it.id, it.title, it.artist, it.artwork)
                },
            )
        }
        val payload = app.ytmdesk.android.connect.LanSyncVaultPayload(
            pinnedIds = opts.pinnedShortcuts,
            blockedArtists = opts.blockedArtists.toList(),
            lyricOffsets = emptyMap(),
            lastPlayback = localPlayback,
        )
        val merged = app.ytmdesk.android.connect.LanHubClient.syncVault(ip, payload)
        if (merged == null) {
            if (!silent) lanSyncMessageMutable.value = "无法连接电脑同步服务（请确认 PC 端已升级到 1.1.0）"
            return
        }
        preferences.update { cur ->
            cur.copy(
                pinnedShortcuts = (cur.pinnedShortcuts + merged.pinnedIds).distinct(),
                blockedArtists = cur.blockedArtists + merged.blockedArtists,
            )
        }
        merged.lyricOffsets.forEach { (trackKey, sec) ->
            val id = trackKey.removePrefix("online:")
            if (id.length == 11) {
                preferences.setLyricOffset(id, "auto", (sec * 1000.0).toInt())
            }
        }
        lanSyncMessageMutable.value = "已同步：置顶 ${merged.pinnedIds.size} 项 · 屏蔽艺人 ${merged.blockedArtists.size} 位 · 歌词轴 ${merged.lyricOffsets.size} 首"
    }

    fun foreground(value: Boolean) {
        desk.appForeground.value = value
        if (foregroundFlow.value == value) return
        foregroundFlow.value = value
        if (value) {
            sync(true)
            startLanHubPolling()
        } else {
            lanPollJob?.cancel()
            lanPollJob = null
            runCatching { coil3.SingletonImageLoader.get(desk).memoryCache?.clear() }
        }
    }
    fun refreshAccount() {
        refreshSavedAccounts()
        val nowSignedIn = gateway.signedIn
        signedInMutable.value = nowSignedIn
        if (observedCookie != gateway.api.cookie) {
            val becameSignedIn = nowSignedIn && observedCookie != gateway.api.cookie
            observedCookie = gateway.api.cookie
            autoDownloadLikedChecked = false
            homeRecapsMutable.value = emptyList()
            if (becameSignedIn) {
                announceLoginOnNextProfile = true
                viewModelScope.launch {
                    runCatching { libraryPage(LibraryCategory.Playlists, null) }
                }
            }
            home()
        }
        refreshAccountProfile()
        if (nowSignedIn && !autoDownloadLikedChecked && preferences.state.value.autoDownloadLiked) {
            autoDownloadLikedChecked = true
            downloadLikedCollection()
        }
    }
    internal fun refreshSavedAccounts() {
        val (active, list) = secrets.listAccounts()
        activeAccountIdMutable.value = active
        savedAccountsMutable.value = list
    }
    internal fun refreshAccountProfile() {
        refreshSavedAccounts()
        signedInMutable.value = gateway.signedIn
        if (!gateway.signedIn) {
            accountProfileMutable.value = AccountProfile()
            announceLoginOnNextProfile = false
            return
        }
        viewModelScope.launch {
            val profile = gateway.accountProfile()
            accountProfileMutable.value = profile
            activeAccountIdMutable.value?.let { aid ->
                if (profile.name.isNotBlank() || profile.avatar.isNotBlank()) {
                    secrets.updateAccountProfile(aid, profile.name, profile.handle, profile.avatar)
                    refreshSavedAccounts()
                }
            }
            if (announceLoginOnNextProfile) {
                announceLoginOnNextProfile = false
                val msg = if (profile.name.isNotBlank()) "已登录：${profile.name}" else "已登录"
                desk.offlineToast.tryEmit(msg)
            }
        }
    }
    internal fun prepareForFreshLogin() {
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            android.webkit.WebStorage.getInstance().deleteAllData()
        }
    }
    internal fun switchAccount(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (secrets.switchAccount(id, gateway.api)) {
                withContext(Dispatchers.Main) {
                    refreshAccount()
                }
            }
        }
    }
    internal fun removeAccount(id: String, showLogoutToast: Boolean = false) {
        val active = activeAccountIdMutable.value
        secrets.removeAccount(id)
        if (active == id) {
            controller?.pause()
            if (!secrets.restore(gateway.api)) {
                gateway.api.cookie = null; gateway.api.visitorData = null; gateway.api.dataSyncId = null; gateway.api.authUser = "0"
                prepareForFreshLogin()
                viewModelScope.launch { desk.offlineLibrarySnapshot.clearAccountData() }
                catalogCollectionsMutable.value = emptyList()
                homeFeedMutable.value = null
                homeRecapsMutable.value = emptyList()
            }
            accountProfileMutable.value = AccountProfile()
        }
        signedInMutable.value = gateway.signedIn
        refreshAccount()
        if (showLogoutToast) {
            desk.offlineToast.tryEmit("已退出登录")
        }
    }
    fun logout() {
        val active = activeAccountIdMutable.value
        if (active != null) {
            removeAccount(active, showLogoutToast = true)
            return
        }
        controller?.pause()
        secrets.clear()
        gateway.api.cookie = null; gateway.api.visitorData = null; gateway.api.dataSyncId = null; gateway.api.authUser = "0"
        prepareForFreshLogin()
        viewModelScope.launch { desk.offlineLibrarySnapshot.clearAccountData() }
        catalogCollectionsMutable.value = emptyList()
        homeFeedMutable.value = null
        homeRecapsMutable.value = emptyList()
        accountProfileMutable.value = AccountProfile()
        signedInMutable.value = false
        refreshAccount()
        desk.offlineToast.tryEmit("已退出登录")
    }
    internal fun getNeteaseLink(trackId: String): String = translator.getNeteaseLink(trackId)
    internal fun setNeteaseLink(trackId: String, value: String): String {
        val saved = translator.setNeteaseLink(trackId, value)
        translationRetryNonce.value++
        return saved
    }
    internal val translationDiagnostics = translator.diagnostics
    internal fun retryMissingTranslation() {
        state.value.current?.id?.let(translator::clearTrackCache)
        translationRetryNonce.value++
    }
    internal suspend fun saveEditedLyrics(track: Track, rawLrc: String) {
        val candidate = app.ytmdesk.android.lyrics.LyricsSources.candidate("saved", rawLrc, "手动编辑")
            ?.copy(pinned = true) ?: throw IllegalArgumentException("无法识别 LRC 或歌词文本")
        lyricsRepository.save(track.id, rawLrc, "手动编辑", pinned = true, key = "saved", track = track)
        translator.clearTrackCache(track.id)
        if (state.value.current?.id == track.id) {
            mutable.update { current ->
                val others = current.candidates.filterNot { it.key == "saved" }
                current.copy(
                    candidates = listOf(candidate) + others,
                    selectedSource = "saved",
                    lyrics = candidate.lyrics,
                    activeLyricService = "本地歌词",
                    lyricsError = null,
                )
            }
        }
        translationRetryNonce.value++
    }
    internal fun retryLyricsAndEnrichment() {
        state.value.current?.id?.let(translator::clearTrackCache)
        translationRetryNonce.value++
        retryLyrics()
    }
    internal suspend fun loadComments(id: String, newestFirst: Boolean): CommentsPage =
        gateway.comments(id, newestFirst)
    internal suspend fun loadRadioTracks(id: String): List<Track> =
        filterBlockedTracks(gateway.radio(id))
    internal fun blockArtist(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        preferences.update { it.copy(blockedArtists = it.blockedArtists + clean) }
    }
    internal fun unblockArtist(name: String) {
        preferences.update { it.copy(blockedArtists = it.blockedArtists - name) }
    }
    internal fun filterBlockedTracks(list: List<Track>): List<Track> {
        val blocked = preferences.state.value.blockedArtists
        if (blocked.isEmpty()) return list
        val lowered = blocked.map { it.lowercase() }.toSet()
        return list.filterNot { track ->
            track.artist.split(',', '•', '·', '&').any { part -> part.trim().lowercase() in lowered }
        }
    }
    internal fun setAudioEffects(speed: Float, pitch: Float, reverb: String) {
        preferences.update { it.copy(playbackSpeed = speed, playbackPitch = pitch, reverbPreset = reverb) }
    }
    internal fun resetAudioEffects() = preferences.update {
        it.copy(
            playbackSpeed = 1f,
            playbackPitch = 0f,
            reverbPreset = "off",
            vocalRemoval = false,
            loudnessNormalization = false,
            skipSilence = false,
            crossfadeSeconds = 0,
        )
    }
    internal fun enqueueNext(track: Track) {
        if (isRemote()) { remoteCommand("queue-add-next", id = track.id); return }
        val p = controller ?: return
        if (p.mediaItemCount == 0) { playRelated(track); return }
        if (preferences.state.value.preventDuplicates) {
            val existingIdx = (0 until p.mediaItemCount).indexOfFirst { p.getMediaItemAt(it).mediaId == track.id }
            if (existingIdx == p.currentMediaItemIndex) return
            if (existingIdx >= 0) {
                val targetIdx = (p.currentMediaItemIndex + 1).coerceAtMost(p.mediaItemCount - 1)
                val adjusted = if (existingIdx < targetIdx) targetIdx - 1 else targetIdx
                p.moveMediaItem(existingIdx, adjusted)
                sync(refreshQueue = true)
                return
            }
        }
        val insertAt = (p.currentMediaItemIndex + 1).coerceIn(0, p.mediaItemCount)
        p.addMediaItem(insertAt, track.mediaItem())
        sync(refreshQueue = true)
    }
    internal fun enqueueAppend(track: Track) {
        if (isRemote()) { remoteCommand("queue-add", id = track.id); return }
        val p = controller ?: return
        if (p.mediaItemCount == 0) { playRelated(track); return }
        if (preferences.state.value.preventDuplicates && (0 until p.mediaItemCount).any { p.getMediaItemAt(it).mediaId == track.id }) return
        p.addMediaItem(track.mediaItem())
        sync(refreshQueue = true)
    }
    internal fun removeFromQueue(index: Int) {
        if (isRemote()) return
        val p = controller ?: return
        if (index in 0 until p.mediaItemCount && index != p.currentMediaItemIndex) {
            p.removeMediaItem(index)
            sync(refreshQueue = true)
        }
    }
    internal fun moveQueueItem(from: Int, to: Int) {
        if (isRemote()) return
        val p = controller ?: return
        if (from in 0 until p.mediaItemCount && to in 0 until p.mediaItemCount && from != to) {
            p.moveMediaItem(from, to)
            sync(refreshQueue = true)
        }
    }
    internal fun clearUpcomingQueue() {
        if (isRemote()) return
        val p = controller ?: return
        val nextStart = p.currentMediaItemIndex + 1
        if (p.currentMediaItemIndex >= 0 && nextStart < p.mediaItemCount) {
            p.removeMediaItems(nextStart, p.mediaItemCount)
            sync(refreshQueue = true)
        }
    }
    internal fun downloadTrack(track: Track) {
        downloadTracks { listOf(track) }
    }
    internal fun playCollectionTracks(item: MusicCollection, appendOnly: Boolean = false) {
        if (isRemote()) return
        viewModelScope.launch {
            mutable.update { it.copy(loading = true, error = null) }
            try {
                val tracks = filterBlockedTracks(allCollectionTracks(item))
                if (tracks.isEmpty()) {
                    mutable.update { it.copy(offlineNotice = "暂未找到可播放曲目") }
                } else if (!appendOnly) {
                    playOnPhone(tracks.first(), tracks, queueInPlaybackOrder = true)
                } else {
                    val p = controller ?: return@launch
                    if (p.mediaItemCount == 0) playOnPhone(tracks.first(), tracks, queueInPlaybackOrder = true)
                    else {
                        p.addMediaItems(tracks.map { it.mediaItem() })
                        sync(refreshQueue = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("catalog.collection_play.failed", e)
                mutable.update { it.copy(error = "无法读取合集曲目") }
            } finally {
                mutable.update { it.copy(loading = false) }
            }
        }
    }
    internal fun resetOverlayPosition() {
        preferences.update { it.copy(overlayEnabled = true, overlayLocked = false, overlayX = 0, overlayY = 140) }
        FloatingOverlayService.sync(desk, preferences.state.value)
    }
    private var lyricsJob: Job? = null
    private var pendingHandoffLyrics: Pair<String, LyricsCandidate>? = null
    private data class WarmLyrics(val trackId: String, val rows: List<LyricsCandidate>, val statuses: Map<String, String>)
    @Volatile private var warmed: WarmLyrics? = null
    internal suspend fun searchLyrics(title: String, artist: String): ManualLyricResults =
        lyricsRepository.sources.manualSearch(title, artist)

    internal suspend fun useSearchedLyrics(trackId: String, entry: ManualLyric): Boolean {
        if (state.value.current?.id != trackId) return false
        val candidate = lyricsRepository.sources.loadManual(entry) ?: return false
        if (state.value.current?.id != trackId) return false
        lyricsRepository.save(trackId, candidate.raw, candidate.lyrics.source, key = candidate.key, track = state.value.current)
        if (state.value.current?.id != trackId) return false
        mutable.update { current ->
            current.copy(selectedSource = candidate.key, lyrics = candidate.lyrics, activeLyricService = candidate.service,
                candidates = lyricsRepository.sorted(listOf(candidate) + current.candidates.filterNot { it.key == candidate.key }))
        }
        return true
    }

    internal fun moveLyricSource(name: String, delta: Int) {
        lyricsRepository.moveSource(name, delta)
        applySourceOrder()
    }
    internal fun resetLyricSourceOrder() {
        lyricsRepository.resetSourceOrder()
        applySourceOrder()
    }
    private fun applySourceOrder() {
        mutable.update { current ->
            val sorted = lyricsRepository.sorted(current.candidates)
            val automatic = sorted.firstOrNull().takeIf { current.selectedSource == null }
            current.copy(candidates = sorted, lyrics = automatic?.lyrics ?: current.lyrics,
                activeLyricService = automatic?.service ?: current.activeLyricService)
        }
    }
    fun retryLyrics() { state.value.current?.let { startLyrics(it) } }
    private fun startLyrics(track: Track, saveResult: Boolean = true) {
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch { fetchLyrics(track, saveResult) }
    }
    fun chooseSource(key: String?): Boolean {
        val track = state.value.current ?: return false
        val choice = if (key == null) lyricsRepository.sorted(state.value.candidates.filterNot { it.pinned }).firstOrNull() else state.value.candidates.find { it.key == key }
        if (key != null && choice == null) return false
        if (key == null) lyricsJob?.cancel()
        mutable.update { it.copy(selectedSource = key, lyrics = choice?.lyrics ?: it.lyrics, activeLyricService = choice?.service ?: it.activeLyricService) }
        viewModelScope.launch {
            try {
                if (key == null) {
                    lyricsRepository.unpin(track.id)
                    if (state.value.current?.id == track.id && state.value.selectedSource == null) startLyrics(track)
                }
                else if (choice != null) lyricsRepository.save(track.id, choice.raw, choice.lyrics.source, key = choice.key, track = track)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Diagnostics.record("lyrics.save.failed", e); mutable.update { it.copy(lyricsError = "歌词选择未能保存到本地") } }
        }
        return true
    }
    private var request: Job? = null
    private var controller: MediaController? = null
    private val connection = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    init {
        connection.addListener({
            runCatching { connection.get() }.onSuccess { player ->
                controller = player
                mutable.update { it.copy(ready = true) }
                player.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        sync(events.contains(Player.EVENT_TIMELINE_CHANGED))
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        Diagnostics.record("playback.${error.errorCode}", error)
                        sync()
                    }
                })
                sync(true)
                // Keep position sampled in foreground, or in background while floating overlay / Listen Together is active.
                viewModelScope.launch {
                    combine(
                        foregroundFlow,
                        preferences.state,
                        listenTogether,
                    ) { isFg, prefs, lt ->
                        Triple(isFg, prefs.overlayEnabled || prefs.nowWidgetEnabled, lt.role != LtRole.NONE)
                    }.distinctUntilChanged().collectLatest { (isFg, hasOverlay, inLt) ->
                        if (!isFg && !hasOverlay && !inLt) return@collectLatest
                        val activeDelay = if (isFg) 350L else 500L
                        while (isActive) {
                            if (player.isPlaying) { sync(); delay(activeDelay) }
                            else delay(1000)
                        }
                    }
                }
                viewModelScope.launch { desk.resolvedAudio.collect { if (player.playbackState == Player.STATE_BUFFERING) sync() } }
            }.onFailure { mutable.update { it.copy(error = "无法连接播放服务") } }
        }, androidx.core.content.ContextCompat.getMainExecutor(app))
        home()
        refreshAccountProfile()
        viewModelScope.launch {
            if (preferences.state.value.allowRemoteHost) connectServer.start()
        }
        viewModelScope.launch {
            listenTogetherController.syncCommands.collect { cmd -> applyListenTogetherSync(cmd) }
        }
        viewModelScope.launch {
            listenTogetherController.hostSyncNeeded.collect { broadcastListenTogetherFull("change_track") }
        }
        viewModelScope.launch {
            var prevTrack: String? = null
            var prevPlaying: Boolean? = null
            var prevPos = 0L
            var prevVol = -1f
            var prevAt = android.os.SystemClock.elapsedRealtime()
            var lastHeartbeatAt = prevAt
            while (isActive) {
                if (listenTogether.value.role != LtRole.HOST) {
                    prevTrack = null; prevPlaying = null
                    listenTogether.first { it.role == LtRole.HOST }
                    prevAt = android.os.SystemClock.elapsedRealtime()
                    lastHeartbeatAt = prevAt
                    continue
                }
                delay(450)
                if (android.os.SystemClock.elapsedRealtime() < suppressLtHostUntil) continue
                val cur = state.value
                val track = cur.current ?: continue
                if (!track.id.matches(Regex("[A-Za-z0-9_-]{11}"))) continue
                val now = android.os.SystemClock.elapsedRealtime()
                val elapsed = (now - prevAt).coerceAtLeast(0L)
                prevAt = now
                val pos = if (cur.playing && cur.sampledAt > 0L) {
                    (cur.position + ((now - cur.sampledAt) * cur.playbackRate).toLong()).coerceAtLeast(0L)
                } else cur.position
                when {
                    prevTrack != track.id -> {
                        prevTrack = track.id; prevPlaying = cur.playing; prevPos = pos; lastHeartbeatAt = now
                        broadcastListenTogetherFull("change_track")
                    }
                    prevPlaying != cur.playing -> {
                        prevPlaying = cur.playing; prevPos = pos; lastHeartbeatAt = now
                        listenTogetherController.sendPlaybackAction(if (cur.playing) "play" else "pause", track.id, pos)
                    }
                    else -> {
                        val expected = if (cur.playing) prevPos + (elapsed * cur.playbackRate).toLong() else prevPos
                        val jumped = kotlin.math.abs(pos - expected) > 1200L
                        val heartbeat = cur.playing && (now - lastHeartbeatAt >= 4000L)
                        if (jumped || heartbeat) {
                            lastHeartbeatAt = now
                            listenTogetherController.sendPlaybackAction(if (jumped) "seek" else "play", track.id, pos)
                        }
                        prevPos = pos
                    }
                }
                if (prevVol >= 0f && kotlin.math.abs(cur.volume - prevVol) > 0.04f) {
                    listenTogetherController.sendPlaybackAction("set_volume", track.id, volume = cur.volume)
                }
                prevVol = cur.volume
            }
        }
        viewModelScope.launch {
            preferences.state.map { (it.overlayEnabled to it.nowWidgetEnabled) }.distinctUntilChanged()
                .collect { FloatingOverlayService.sync(desk, preferences.state.value) }
        }
        desk.remoteCommandHandler = { cmd, pos ->
            remoteCommand(cmd, value = pos)
        }
        viewModelScope.launch {
            combine(state, devices) { cur, dev ->
                val host = dev.connected
                val track = cur.current
                if (host != null && cur.remotePlayback && track != null) {
                    RemotePlaybackSnapshot(
                        hostName = host.name,
                        track = track,
                        playing = cur.playing,
                        positionMs = cur.position,
                        durationMs = cur.duration,
                        sampledAtMs = cur.sampledAt,
                        playbackRate = cur.playbackRate,
                        shuffle = cur.shuffle,
                        repeat = cur.repeat,
                    )
                } else null
            }.distinctUntilChanged().collect { snap ->
                desk.remotePlaybackState.value = snap
                if (snap != null) {
                    runCatching { desk.startService(android.content.Intent(desk, PlaybackService::class.java)) }
                }
            }
        }
        viewModelScope.launch {
            var lastWidgetTrackId = ""
            var lastWidgetPlaying: Boolean? = null
            var lastWidgetLyric = ""
            var lastWidgetPosMs = -10_000L
            var lastWidgetFav: Boolean? = null
            combine(
                combine(state, preferences.lyricOffsetUpdates) { cur, _ ->
                    val lyrics = if (cur.desktopLyricsEnabled) cur.desktopLyrics ?: cur.lyrics else cur.lyrics
                    val trackId = cur.current?.id
                    val src = if (trackId != null) {
                        if (cur.desktopLyricsEnabled && cur.desktopLyrics != null) "desktop:${cur.desktopLyricKey ?: lyrics?.source}"
                        else cur.selectedSource ?: cur.candidates.firstOrNull { it.lyrics === lyrics }?.key ?: cur.activeLyricService ?: lyrics?.source.orEmpty()
                    } else ""
                    val offset = if (trackId != null) preferences.lyricOffset(trackId, src) else 0
                    Pair(Triple(cur, lyrics, offset), src)
                },
                translated,
                romanized,
            ) { (base, offsetSrc), tr, rom ->
                val (cur, lyrics, offset) = base
                val track = cur.current
                val rows = tr?.takeIf { !cur.desktopLyricsEnabled && it.lyrics == lyrics }?.rows.orEmpty()
                val prevFloat = desk.floatingState.value
                val usePrevClock = track != null && prevFloat.trackId == track.id && prevFloat.sampledAtMs > cur.sampledAt
                desk.floatingState.value = FloatingSnapshot(
                    trackId = track?.id,
                    title = track?.title.orEmpty(),
                    artist = track?.artist.orEmpty(),
                    artwork = track?.artwork.orEmpty(),
                    playing = if (usePrevClock) prevFloat.playing else cur.playing,
                    positionMs = if (usePrevClock) prevFloat.positionMs else cur.position,
                    durationMs = if (usePrevClock && prevFloat.durationMs > 0L) prevFloat.durationMs else cur.duration,
                    sampledAtMs = if (usePrevClock) prevFloat.sampledAtMs else cur.sampledAt,
                    playbackRate = if (usePrevClock) prevFloat.playbackRate else cur.playbackRate,
                    lyrics = lyrics,
                    translations = rows,
                    romanizations = rom,
                    offsetMs = offset,
                    offsetSource = offsetSrc,
                )
                if (track != null) {
                    val activeLyric = if (lyrics != null && lyrics.synced && lyrics.lines.isNotEmpty()) {
                        val adjPos = cur.position + offset
                        lyrics.lines.lastOrNull { it.start <= adjPos }?.text?.trim().orEmpty()
                    } else ""
                    val fav = WidgetStateStore.isTrackFavorited(desk, track.id)
                    val posDelta = kotlin.math.abs(cur.position - lastWidgetPosMs)
                    val changed = track.id != lastWidgetTrackId ||
                        cur.playing != lastWidgetPlaying ||
                        activeLyric != lastWidgetLyric ||
                        fav != lastWidgetFav ||
                        (cur.playing && posDelta >= 3_000L)
                    if (changed) {
                        lastWidgetTrackId = track.id
                        lastWidgetPlaying = cur.playing
                        lastWidgetLyric = activeLyric
                        lastWidgetPosMs = cur.position
                        lastWidgetFav = fav
                        DeskMediaWidgetProvider.updateSnapshot(
                            desk,
                            WidgetTrackSnapshot(
                                trackId = track.id,
                                title = track.title.ifBlank { "YTM Desk Next" },
                                artist = track.artist.ifBlank { "点击打开播放器" },
                                artworkUrl = track.artwork,
                                playing = cur.playing,
                                positionMs = cur.position.coerceAtLeast(0L),
                                durationMs = cur.duration.coerceAtLeast(0L),
                                lyricLine = activeLyric,
                                favorited = fav,
                            ),
                        )
                    }
                }
            }.collect { }
        }
        viewModelScope.launch {
            combine(
                preferences.state.map { it.pinnedShortcuts }.distinctUntilChanged(),
                catalogCollections,
                homeFeed,
            ) { pins, cols, feed ->
                val out = linkedMapOf<String, WidgetPlaylistEntry>()
                pins.forEach { raw ->
                    val parts = raw.split('|')
                    val id = parts.getOrNull(0)?.trim().orEmpty()
                    if (id.isNotBlank() && !id.startsWith("track:")) {
                        out.putIfAbsent(
                            id,
                            WidgetPlaylistEntry(
                                id = id,
                                title = parts.getOrNull(1)?.trim().orEmpty().ifBlank { id },
                                subtitle = parts.getOrNull(2)?.trim().orEmpty(),
                                artworkUrl = parts.getOrNull(3)?.trim().orEmpty(),
                            ),
                        )
                    }
                }
                cols.forEach { col ->
                    if (out.size < 4 && col.id.isNotBlank()) {
                        out.putIfAbsent(
                            col.id,
                            WidgetPlaylistEntry(col.id, col.title, col.subtitle, col.artwork),
                        )
                    }
                }
                feed?.shelves.orEmpty().forEach { shelf ->
                    shelf.collections.forEach { col ->
                        if (out.size < 4 && col.id.isNotBlank()) {
                            out.putIfAbsent(
                                col.id,
                                WidgetPlaylistEntry(col.id, col.title, col.subtitle, col.artwork),
                            )
                        }
                    }
                }
                if (out.isEmpty()) {
                    out["VLLM"] = WidgetPlaylistEntry("VLLM", "喜欢的歌曲", "自动播放列表", "")
                }
                out.values.take(4)
            }.distinctUntilChanged().collect { entries ->
                PlaylistWidgetProvider.updateCollections(desk, entries)
            }
        }
        viewModelScope.launch {
            combine(
                state.map { current ->
                    if (current.desktopLyricsEnabled && current.desktopLyrics != null) null
                    else current.current?.let { track -> current.lyrics?.let { track to it } }
                }.distinctUntilChanged(),
                translator.configuration,
                preferences.state.map { it.lyricsTranslation }.distinctUntilChanged(),
                translationRetryNonce,
            ) { song, config, show, _ -> Triple(song, config, show) }.collectLatest { (song, config, show) ->
                translated.value = null
                if (!show || song == null) return@collectLatest
                val (track, lyrics) = song
                delay(250)
                translator.fill(track, lyrics, config, awaitStableLyrics = {
                    withTimeoutOrNull(4_000) {
                        state.first { !it.lyricsLoading || it.current?.id != track.id || it.lyrics != lyrics }
                    }
                    state.value.current?.id == track.id && state.value.lyrics == lyrics
                }) { translated.value = it }
            }
        }
        viewModelScope.launch {
            combine(
                state.map { current ->
                    val lyrics = if (current.desktopLyricsEnabled) current.desktopLyrics ?: current.lyrics else current.lyrics
                    lyrics
                }.distinctUntilChanged(),
                preferences.state.map { it.lyricsRomanization }.distinctUntilChanged(),
                translationRetryNonce,
            ) { lyrics, show, _ -> lyrics to show }.collectLatest { (lyrics, show) ->
                romanized.value = emptyMap()
                if (!show || lyrics == null) return@collectLatest
                try { romanized.value = romanizeWithOnlineFallback(lyrics.lines) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Diagnostics.record("lyrics.romanization.failed", e) }
            }
        }
        refreshOnlineState()
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
        viewModelScope.launch {
            preferences.state.map { it.offlineMode }.distinctUntilChanged().collect { manual ->
                val quality = desk.networkTracker.updateManualOffline(manual)
                desk.networkQuality.value = quality
                mutable.update { it.copy(manualOfflineMode = manual, networkQuality = quality) }
            }
        }
        viewModelScope.launch {
            desk.networkQuality.collect { quality ->
                mutable.update { if (it.networkQuality == quality) it else it.copy(networkQuality = quality) }
            }
        }
        viewModelScope.launch {
            offline.changes.collectLatest { val tracks = offline.tracks(); mutable.update { it.copy(downloads = tracks) } }
        }
        viewModelScope.launch { val saved = recents.read(); mutable.update { it.copy(recent = saved) } }
        viewModelScope.launch {
            state.map { it.current }.distinctUntilChanged { a, b -> a?.id == b?.id }.collectLatest { track ->
                lyricsJob?.cancel()
                val prepared = warmed?.takeIf { it.trackId == track?.id }
                val handoff = pendingHandoffLyrics?.takeIf { !isRemote() && it.first == track?.id }?.second
                pendingHandoffLyrics = null
                val candidates = lyricsRepository.sorted((prepared?.rows.orEmpty() + listOfNotNull(handoff)).filter {
                    it.pinned || it.service !in disabledLyricSources.value
                })
                val first = candidates.firstOrNull()
                mutable.update { it.copy(lyrics = first?.lyrics, candidates = candidates, sourceStatus = prepared?.statuses.orEmpty(),
                    selectedSource = first?.takeIf { candidate -> candidate.pinned }?.key,
                    activeLyricService = first?.service, lyricsLoading = track != null, lyricsError = null) }
                if (track != null) {
                    startLyrics(track)
                    if (!state.value.remotePlayback) {
                        viewModelScope.launch {
                            val orig = OriginalTitleResolver.resolve(desk, track.id)
                            if (!orig.isNullOrBlank()) {
                                val formatted = OriginalTitleResolver.formatBilingualTitle(orig, track.title, track.artist)
                                if (formatted != track.title) {
                                    mutable.update { cur ->
                                        cur.copy(
                                            queue = cur.queue.map { q -> if (q.id == track.id) q.copy(title = formatted) else q },
                                            tracks = cur.tracks.map { t -> if (t.id == track.id) t.copy(title = formatted) else t },
                                            recent = cur.recent.map { r -> if (r.id == track.id) r.copy(title = formatted) else r },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (track.artist.isBlank() && !state.value.remotePlayback) {
                        viewModelScope.launch {
                            val fallbackArtist = gateway.songArtistFallback(track.id)
                            if (fallbackArtist.isNotBlank()) {
                                mutable.update { cur ->
                                    cur.copy(queue = cur.queue.map { q ->
                                        if (q.id == track.id && q.artist.isBlank()) q.copy(artist = fallbackArtist) else q
                                    })
                                }
                            }
                        }
                    }
                    try { val history = recents.record(track); mutable.update { it.copy(recent = history) } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Playback remains available when history storage is full. */ }
                }
            }
        }
        viewModelScope.launch {
            combine(
                state.map { if (it.playing && !it.remotePlayback && !it.lyricsLoading) it.nextLyricTrack else null }.distinctUntilChanged(),
                preferences.state.map { it.lyricsPrefetch }.distinctUntilChanged(),
            ) { track, enabled -> track.takeIf { enabled } }.collectLatest { next ->
                if (next == null || next.id == warmed?.trackId) return@collectLatest
                delay(500)
                try {
                    withTimeoutOrNull(12_000) {
                        lyricsRepository.discover(
                            next,
                            gateway,
                            0,
                            saveResult = false,
                            offlineOnly = state.value.isOffline || state.value.isWeakNetwork,
                        ) { rows, statuses ->
                            if (rows.isNotEmpty()) warmed = WarmLyrics(next.id, rows, statuses)
                        }
                    }
                    if (preferences.state.value.lyricsRomanization) {
                        warmed?.takeIf { it.trackId == next.id }?.rows?.firstOrNull()?.lyrics?.lines?.let { romanize(it) }
                    }
                } catch (error: CancellationException) { throw error }
                catch (error: Exception) { Diagnostics.record("lyrics.prefetch.failed", error) }
            }
        }
    }
    private fun sync(refreshQueue: Boolean = false) {
        if (devicesMutable.value.connected != null) return
        val p = controller ?: return
        val queue = if (!refreshQueue && state.value.queue.size == p.mediaItemCount) state.value.queue else (0 until p.mediaItemCount).map { index ->
            val item = p.getMediaItemAt(index)
            OriginalTitleResolver.applyCached(
                desk,
                Track(item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), item.mediaMetadata.artworkUri?.toString().orEmpty()),
            )
        }
        val next = queue.getOrNull(p.nextMediaItemIndex)?.takeIf { p.repeatMode != Player.REPEAT_MODE_ONE && it.id != queue.getOrNull(p.currentMediaItemIndex)?.id }
        val resolving = p.duration <= 0 && desk.resolvedAudio.value != p.currentMediaItem?.mediaId
        val playbackError = p.playerError?.let { error ->
            if (resolving) "无法获取音源，请检查网络后重试"
            else "音频播放失败，请重试（${error.errorCodeName}）"
        }
        val nextTrackId = queue.getOrNull(p.currentMediaItemIndex)?.id
        mutable.update { prev ->
            val trackChanged = nextTrackId != prev.current?.id
            prev.copy(
                playing = p.isPlaying, buffering = p.playbackState == Player.STATE_BUFFERING,
                resolvingAudio = resolving, playbackError = playbackError, nextLyricTrack = next,
                queue = queue, index = p.currentMediaItemIndex, shuffle = p.shuffleModeEnabled, repeat = p.repeatMode, volume = p.volume,
                position = p.currentPosition.coerceAtLeast(0), duration = p.duration.coerceAtLeast(0),
                sampledAt = android.os.SystemClock.elapsedRealtime(), playbackRate = p.playbackParameters.speed.toDouble(), remotePlayback = false,
                lyrics = if (trackChanged) null else prev.lyrics,
                candidates = if (trackChanged) emptyList() else prev.candidates,
                sourceStatus = if (trackChanged) emptyMap() else prev.sourceStatus,
                selectedSource = if (trackChanged) null else prev.selectedSource,
                activeLyricService = if (trackChanged) null else prev.activeLyricService,
                desktopLyrics = if (trackChanged) null else prev.desktopLyrics,
                desktopLyricKey = if (trackChanged) null else prev.desktopLyricKey,
                desktopLyricRevision = if (trackChanged) -1 else prev.desktopLyricRevision,
                lyricsLoading = if (trackChanged) nextTrackId != null else prev.lyricsLoading,
                lyricsError = if (trackChanged) null else prev.lyricsError,
            )
        }
    }
    fun home() = load(home = true) { gateway.homePage() }

    internal fun loadMoreHome() {
        val current = homeFeedMutable.value ?: return
        val next = current.continuation ?: return
        if (request?.isActive == true) return
        request = viewModelScope.launch {
            mutable.update { it.copy(loading = true, error = null) }
            try {
                val page = gateway.homePage(next, asGuest = current.guestFallback)
                rememberHomeRecaps(page)
                val shelves = if (page.shelves.isEmpty() && (page.tracks.isNotEmpty() || page.collections.isNotEmpty()))
                    listOf(CatalogShelf("更多推荐", page.tracks, page.collections)) else page.shelves
                homeFeedMutable.value = current.copy(
                    tracks = (current.tracks + page.tracks).distinctBy { it.id },
                    collections = (current.collections + page.collections).distinctBy { it.key },
                    shelves = (current.shelves + shelves).distinct(),
                    continuation = page.continuation.takeUnless { it == next },
                )
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                Diagnostics.record("catalog.home.more_failed", error)
                mutable.update { it.copy(error = "无法加载更多推荐，请重试") }
            } finally { mutable.update { it.copy(loading = false) } }
        }
    }

    internal fun setSmartDownloads(enabled: Boolean) {
        preferences.update { it.copy(smartDownloads = enabled) }
        SmartDownloads.apply(desk, enabled, runOnce = enabled)
    }
    fun downloadCurrent() { state.value.current?.let { track -> downloadTracks { listOf(track) } } }

    internal fun downloadCollection(item: MusicCollection) = downloadTracks { allCollectionTracks(item) }

    internal fun downloadLikedCollection() = downloadTracks {
        val page = libraryPage(LibraryCategory.Songs, null)
        page.tracks
    }

    internal fun isShortcutPinned(id: String): Boolean =
        preferences.state.value.pinnedShortcuts.any { it.startsWith("$id|") }

    internal fun togglePinShortcut(id: String, title: String, subtitle: String, artwork: String) {
        val cleanTitle = title.replace('|', ' ').replace('\n', ' ').trim()
        val cleanSub = subtitle.replace('|', ' ').replace('\n', ' ').trim()
        val cleanArt = artwork.replace('|', ' ').replace('\n', ' ').trim()
        preferences.update { opts ->
            val exists = opts.pinnedShortcuts.any { it.startsWith("$id|") }
            val next = if (exists) {
                opts.pinnedShortcuts.filterNot { it.startsWith("$id|") }
            } else {
                listOf("$id|$cleanTitle|$cleanSub|$cleanArt") + opts.pinnedShortcuts
            }
            opts.copy(pinnedShortcuts = next)
        }
    }

    private var mvJob: Job? = null
    internal fun loadMvVideoFor(trackId: String) {
        if (state.value.isOffline || state.value.isWeakNetwork) return
        if (trackId.startsWith("local:") || mvVideoUrlMutable.value?.first == trackId) return
        mvJob?.cancel()
        mvJob = viewModelScope.launch(Dispatchers.IO) {
            val url = try {
                gateway.videoStreamUrl(trackId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (url != null && mutable.value.current?.id == trackId) {
                mvVideoUrlMutable.value = trackId to url
            }
        }
    }

    internal fun clearMvVideo() {
        mvJob?.cancel()
        mvJob = null
        mvVideoUrlMutable.value = null
    }

    internal suspend fun allCollectionTracks(
        item: MusicCollection, loaded: List<Track> = emptyList(), continuation: String? = null,
    ): List<Track> {
        val tracks = loaded.associateByTo(linkedMapOf()) { it.id }
        if (loaded.isNotEmpty() && continuation == null) return tracks.values.toList()
        val tokens = mutableSetOf<String>()
        var token = continuation
        do {
            if (token != null) check(tokens.size < 100 && tokens.add(token))
            val page = collectionPage(item, token)
            page.tracks.forEach { tracks.putIfAbsent(it.id, it) }
            token = page.continuation
        } while (token != null)
        return tracks.values.toList()
    }

    private var downloadJob: Job? = null
    private val queuedDownloads = java.util.concurrent.ConcurrentLinkedQueue<suspend () -> List<Track>>()
    internal fun cancelDownload() {
        queuedDownloads.clear()
        downloadJob?.cancel()
    }

    private fun downloadTracks(getTracks: suspend () -> List<Track>) {
        if (state.value.downloading != null) {
            queuedDownloads.add(getTracks)
            mutable.update { it.copy(offlineNotice = "已加入下载队列") }
            return
        }
        mutable.update { it.copy(downloading = "pending", offlineNotice = "正在准备下载…") }
        downloadJob = viewModelScope.launch {
            var saved = 0
            var failed = 0
            var totalFound = 0
            var lastFailureReason: String? = null
            try {
                var currentBatch: (suspend () -> List<Track>)? = getTracks
                while (currentBatch != null) {
                    val tracks = currentBatch()
                    totalFound += tracks.size
                    val alreadyDownloaded = tracks.mapNotNullTo(hashSetOf()) { t ->
                        t.id.takeIf { offline.audio(it) != null }
                    }
                    val pending = app.ytmdesk.android.playback.OfflineQueueNavigator.filterBatchDownloadCandidates(
                        tracks,
                        alreadyDownloaded,
                    )
                    mutable.update { it.copy(batchDownloadDone = 0, batchDownloadTotal = pending.size) }
                    for ((index, track) in pending.withIndex()) {
                        mutable.update {
                            it.copy(
                                downloading = track.id,
                                batchDownloadDone = index,
                                batchDownloadTotal = pending.size,
                                offlineNotice = "正在离线下载 ${index + 1} / ${pending.size} 首",
                            )
                        }
                        try {
                            if (offline.save(track)) {
                                saved++
                                lyricsRepository.prefetchForOffline(track, gateway)
                            }
                            mutable.update { it.copy(batchDownloadDone = index + 1) }
                        } catch (error: CancellationException) { throw error }
                        catch (error: Exception) {
                            failed++
                            lastFailureReason = error.message?.takeIf { it.isNotBlank() }?.take(48)
                            Diagnostics.record("offline.download.failed", error)
                        }
                    }
                    currentBatch = queuedDownloads.poll()
                }
                mutable.update { it.copy(offlineNotice = when {
                    totalFound == 0 -> "找不到可下载的歌曲"
                    failed > 0 && lastFailureReason != null -> "已下载 $saved 首，$failed 首失败（$lastFailureReason）"
                    failed > 0 -> "已下载 $saved 首，$failed 首下载失败"
                    saved == 0 -> "这些歌曲已保存到离线音乐"
                    else -> "已下载 $saved 首"
                }) }
            } catch (error: CancellationException) {
                queuedDownloads.clear()
                mutable.update { it.copy(offlineNotice = "已停止下载") }
                throw error
            } catch (error: Exception) {
                Diagnostics.record("offline.collection.failed", error)
                mutable.update { it.copy(offlineNotice = "无法读取合集，请检查网络") }
            } finally {
                val tracks = withContext(NonCancellable) { offline.tracks() }
                mutable.update { it.copy(downloading = null, downloads = tracks, batchDownloadDone = 0, batchDownloadTotal = 0) }
            }
        }
    }
    fun removeDownload(track: Track) {
        viewModelScope.launch {
            try {
                offline.remove(track.id)
                val tracks = offline.tracks()
                mutable.update { it.copy(downloads = tracks, offlineNotice = "已移除离线文件") }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                Diagnostics.record("offline.remove.failed", error)
                mutable.update { it.copy(offlineNotice = "无法移除离线文件") }
            }
        }
    }
    fun search(query: String) = search(query, SearchSection.All)
    internal fun search(query: String, section: SearchSection) {
        val clean = query.trim()
        if (clean.isNotBlank()) {
            lastSearchQuery = clean
            lastSearchSection = section
            searchMetaMutable.value = SearchMeta()
            recordSearchHistory(clean)
            load { gateway.searchPage(clean, section) }
        }
    }
    private var loadMoreSearchJob: Job? = null
    internal fun loadMoreSearch() {
        val meta = searchMetaMutable.value
        val token = meta.continuation ?: return
        val querySnapshot = lastSearchQuery
        val sectionSnapshot = lastSearchSection
        if (meta.loadingMore || querySnapshot.isBlank()) return
        searchMetaMutable.value = meta.copy(loadingMore = true)
        loadMoreSearchJob?.cancel()
        loadMoreSearchJob = viewModelScope.launch {
            try {
                val page = gateway.searchPage(querySnapshot, sectionSnapshot, continuation = token)
                if (lastSearchQuery != querySnapshot || lastSearchSection != sectionSnapshot) return@launch
                val newTracks = filterBlockedTracks(page.tracks).map { OriginalTitleResolver.applyCached(desk, it) }
                val existingTrackIds = mutable.value.tracks.map { it.id }.toSet()
                val addedTracks = newTracks.filterNot { it.id in existingTrackIds }
                if (addedTracks.isNotEmpty()) {
                    mutable.update { cur -> cur.copy(tracks = cur.tracks + addedTracks) }
                    viewModelScope.launch {
                        val updates = mutableMapOf<String, String>()
                        addedTracks.take(12).forEach { t ->
                            val orig = OriginalTitleResolver.resolve(desk, t.id)
                            if (!orig.isNullOrBlank()) {
                                val fmt = OriginalTitleResolver.formatBilingualTitle(orig, t.title, t.artist)
                                if (fmt != t.title) updates[t.id] = fmt
                            }
                        }
                        if (updates.isNotEmpty() && lastSearchQuery == querySnapshot && lastSearchSection == sectionSnapshot) {
                            mutable.update { cur ->
                                cur.copy(tracks = cur.tracks.map { t -> updates[t.id]?.let { t.copy(title = it) } ?: t })
                            }
                        }
                    }
                }
                val existingColKeys = catalogCollectionsMutable.value.map { it.key }.toSet()
                val addedCols = page.collections.filterNot { it.key in existingColKeys }
                if (addedCols.isNotEmpty()) {
                    catalogCollectionsMutable.value = catalogCollectionsMutable.value + addedCols
                }
                searchMetaMutable.value = searchMetaMutable.value.copy(
                    continuation = page.continuation,
                    loadingMore = false,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (lastSearchQuery == querySnapshot && lastSearchSection == sectionSnapshot) {
                    searchMetaMutable.value = searchMetaMutable.value.copy(loadingMore = false)
                }
            }
        }
    }
    internal fun recordSearchHistory(term: String) {
        val clean = term.replace('\n', ' ').trim()
        if (clean.isBlank()) return
        preferences.update { opts ->
            val next = (listOf(clean) + opts.searchHistory.filterNot { it.equals(clean, ignoreCase = true) }).take(20)
            opts.copy(searchHistory = next)
        }
    }
    internal fun removeSearchHistory(term: String) {
        preferences.update { opts ->
            opts.copy(searchHistory = opts.searchHistory.filterNot { it == term })
        }
    }
    internal fun clearSearchHistory() {
        preferences.update { opts -> opts.copy(searchHistory = emptyList()) }
    }
    private fun load(home: Boolean = false, block: suspend () -> CatalogPage) {
        request?.cancel()
        loadMoreSearchJob?.cancel()
        loadMoreSearchJob = null
        if (home) lastSearchQuery = ""
        request = viewModelScope.launch {
            mutable.update { it.copy(loading = true, tracks = emptyList(), error = null) }
            catalogCollectionsMutable.value = emptyList()
            homeFeedMutable.value = null
            if (home) searchMetaMutable.value = SearchMeta()
            try {
                val page = block()
                val filteredShelves = page.shelves.map { shelf ->
                    shelf.copy(tracks = filterBlockedTracks(shelf.tracks).map { OriginalTitleResolver.applyCached(desk, it) })
                }
                val filteredTracks = filterBlockedTracks(page.tracks).map { OriginalTitleResolver.applyCached(desk, it) }
                val filteredPage = page.copy(tracks = filteredTracks, shelves = filteredShelves)
                if (home) {
                    homeFeedMutable.value = filteredPage
                    rememberHomeRecaps(filteredPage)
                    val homeTracks = (filteredTracks + filteredShelves.flatMap { it.tracks }).distinctBy { it.id }.take(16)
                    if (homeTracks.isNotEmpty()) {
                        viewModelScope.launch {
                            val updates = mutableMapOf<String, String>()
                            homeTracks.forEach { t ->
                                val orig = OriginalTitleResolver.resolve(desk, t.id)
                                if (!orig.isNullOrBlank()) {
                                    val fmt = OriginalTitleResolver.formatBilingualTitle(orig, t.title, t.artist)
                                    if (fmt != t.title) updates[t.id] = fmt
                                }
                            }
                            if (updates.isNotEmpty()) {
                                homeFeedMutable.update { cur ->
                                    cur?.copy(
                                        tracks = cur.tracks.map { t -> updates[t.id]?.let { t.copy(title = it) } ?: t },
                                        shelves = cur.shelves.map { s ->
                                            s.copy(tracks = s.tracks.map { t -> updates[t.id]?.let { t.copy(title = it) } ?: t })
                                        },
                                    )
                                }
                                mutable.update { cur ->
                                    cur.copy(tracks = cur.tracks.map { t -> updates[t.id]?.let { t.copy(title = it) } ?: t })
                                }
                            }
                        }
                    }
                } else {
                    val topWithTitle = page.topResult?.let { top ->
                        val t = top.track?.let { OriginalTitleResolver.applyCached(desk, it) }
                        if (t != null) top.copy(title = t.title, track = t) else top
                    }
                    searchMetaMutable.value = SearchMeta(
                        topResult = topWithTitle,
                        didYouMean = page.didYouMean,
                        continuation = page.continuation,
                        loadingMore = false,
                    )
                }
                catalogCollectionsMutable.value = filteredPage.collections
                mutable.update { it.copy(tracks = filteredTracks, loading = false) }
                if (!home && (filteredTracks.isNotEmpty() || page.topResult?.track != null)) {
                    viewModelScope.launch {
                        val updates = mutableMapOf<String, String>()
                        val targets = (listOfNotNull(page.topResult?.track) + filteredTracks).distinctBy { it.id }.take(12)
                        targets.forEach { t ->
                            val orig = OriginalTitleResolver.resolve(desk, t.id)
                            if (!orig.isNullOrBlank()) {
                                val fmt = OriginalTitleResolver.formatBilingualTitle(orig, t.title, t.artist)
                                if (fmt != t.title) updates[t.id] = fmt
                            }
                        }
                        if (updates.isNotEmpty()) {
                            mutable.update { cur ->
                                cur.copy(tracks = cur.tracks.map { t -> updates[t.id]?.let { t.copy(title = it) } ?: t })
                            }
                            searchMetaMutable.update { cur ->
                                val top = cur.topResult
                                val topId = top?.track?.id
                                if (top != null && topId != null && updates[topId] != null) {
                                    val newTitle = updates.getValue(topId)
                                    cur.copy(topResult = top.copy(title = newTitle, track = top.track.copy(title = newTitle)))
                                } else cur
                            }
                        }
                    }
                }
                if (home) {
                    val extras = coroutineScope {
                        val mixes = async {
                            if (!gateway.signedIn || page.guestFallback || page.shelves.any { it.title.contains("Mixed for you", true) ||
                                    it.title.contains("为你混音") || it.title.contains("為你混音") }) null
                            else homeShelf("Mixed for you", gateway::mixedForYou)
                        }
                        val releases = async {
                            if (page.shelves.any { it.title.contains("New releases", true) ||
                                    it.title.contains("新发行") || it.title.contains("新發行") }) null
                            else homeShelf("新发行") { gateway.newReleases(asGuest = page.guestFallback) }
                        }
                        listOfNotNull(mixes.await(), releases.await())
                    }
                    if (extras.isNotEmpty()) {
                        val initial = page.shelves.ifEmpty { listOf(CatalogShelf("推荐", page.tracks, page.collections)) }
                        homeFeedMutable.value = page.copy(shelves = initial + extras)
                    }
                }
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Diagnostics.record(if (home) "catalog.home.failed" else "catalog.search.failed", e)
                val status = (e as? InnerTubeHttpException)?.status?.value
                val message = when (status) {
                    401, 403 -> "内容加载失败（HTTP $status），YouTube Music 拒绝了请求"
                    429 -> "内容加载失败（HTTP 429），请求过多，请稍后重试"
                    in 500..599 -> "内容加载失败（HTTP $status），YouTube Music 服务暂时不可用"
                    null -> "内容加载失败，请检查网络后重试"
                    else -> "内容加载失败（HTTP $status）"
                }
                mutable.update { it.copy(loading = false, error = message) }
            }
        }
    }

    private fun rememberHomeRecaps(page: CatalogPage) {
        if (!gateway.signedIn) return
        homeRecapsMutable.update { (page.recapPlaylists() + it).distinctBy(MusicCollection::id) }
    }

    private suspend fun homeShelf(title: String, fetch: suspend () -> CatalogPage): CatalogShelf? = try {
        withTimeoutOrNull(7_000) { fetch() }?.takeIf { it.tracks.isNotEmpty() || it.collections.isNotEmpty() }
            ?.let { CatalogShelf(title, it.tracks, it.collections) }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (error: Exception) {
        Diagnostics.record("catalog.home.extra_failed", error)
        null
    }
    fun play(track: Track, queue: List<Track>) {
        if (devicesMutable.value.connected != null) { remoteCommand("play-track", id = track.id); return }
        playOnPhone(track, queue)
    }

    fun playRelated(track: Track) {
        if (isRemote()) { remoteCommand("play-track", id = track.id); return }
        playOnPhone(track, listOf(track), queueInPlaybackOrder = true, radio = java.util.UUID.randomUUID().toString())
    }

    fun jumpToQueueTrack(track: Track) {
        val player = controller ?: return
        val index = state.value.queue.indexOfFirst { it.id == track.id }
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    internal fun playShuffledCollection(tracks: List<Track>) {
        if (isRemote() || tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        playOnPhone(shuffled.first(), shuffled, queueInPlaybackOrder = true)
    }

    private fun playOnPhone(track: Track, queue: List<Track>, queueInPlaybackOrder: Boolean = false, radio: String? = null) {
        val p = controller ?: return
        if (state.value.isOffline && !desk.isTrackPlayableOffline(track.id)) {
            desk.offlineToast.tryEmit("当前处于离线模式，该歌曲未下载")
            return
        }
        val items = queue.takeIf { it.any { song -> song.id == track.id } } ?: listOf(track)
        val index = items.indexOfFirst { it.id == track.id }
        mutable.update { it.copy(queue = items, index = index, buffering = true, resolvingAudio = true,
            position = 0, duration = 0, playbackError = null) }
        p.setMediaItems(
            items.map { song ->
                val resolvedArt = desk.resolveCoverUri(song.id, song.artwork)
                song.copy(artwork = resolvedArt).mediaItem(radio = radio)
            },
            index,
            0,
        )
        if (queueInPlaybackOrder && !preferences.state.value.persistentShuffle) p.shuffleModeEnabled = false
        p.prepare(); p.play()
    }
    fun toggle() {
        if (isRemote()) { remoteCommand(if (state.value.playing) "pause" else "resume"); return }
        val player = controller ?: return
        if (player.playerError != null || player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
            mutable.update { it.copy(playbackError = null, buffering = true, resolvingAudio = true) }
            player.prepare()
            player.play()
        } else if (player.playWhenReady) player.pause() else player.play()
    }
    private fun skipOfflineTrack(direction: Int) {
        val p = controller ?: return
        val count = p.mediaItemCount
        if (count <= 0) return
        val ids = (0 until count).map { p.getMediaItemAt(it).mediaId }
        val target = app.ytmdesk.android.playback.OfflineQueueNavigator.findNextPlayableIndex(
            trackIds = ids,
            currentIndex = p.currentMediaItemIndex,
            direction = direction,
            repeatMode = p.repeatMode,
        ) { id -> desk.isTrackPlayableOffline(id) }
        if (target != null) {
            p.seekToDefaultPosition(target)
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        } else {
            desk.offlineToast.tryEmit("离线队列中没有可播放的已下载歌曲")
        }
    }
    fun next() {
        if (isRemote()) remoteCommand("next")
        else if (state.value.isOffline) skipOfflineTrack(1)
        else controller?.seekToNextMediaItem()
    }
    fun previous() {
        if (isRemote()) remoteCommand("previous")
        else if (state.value.isOffline) skipOfflineTrack(-1)
        else controller?.seekToPrevious()
    }
    fun shuffle() { if (isRemote()) remoteCommand("queue-shuffle") else controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun repeat() { if (isRemote()) remoteCommand("queue-repeat") else controller?.let { it.repeatMode = when(it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } } }
    fun seek(position: Long) { if (isRemote()) remoteCommand("seek", value = position) else { controller?.seekTo(position); sync() } }
    internal suspend fun castAudio(id: String) = gateway.castAudio(id)

    internal fun pauseForCast(id: String): Boolean {
        val p = controller ?: return false
        if (isRemote() || p.currentMediaItem?.mediaId != id) return false
        p.pause()
        return true
    }

    fun volume(value: Float) {
        if (isRemote()) remoteCommand("volume-set", value = (value.coerceIn(0f, 1f) * 100).toLong())
        else phoneVolume(value)
    }
    internal fun phoneVolume(value: Float) {
        val volume = value.coerceIn(0f, 1f)
        preferences.update { it.copy(phoneVolume = volume) }
        controller?.volume = volume
    }
    private fun isRemote() = devicesMutable.value.connected != null
    fun hasPhoneTrack() = controller?.currentMediaItem != null

    private val knownHostIps = linkedSetOf<String>()

    suspend fun discoverIp(rawIp: String) {
        val clean = rawIp.trim()
        if (clean.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) {
            knownHostIps.add(clean)
            discover()
        }
    }

    suspend fun discover() {
        if (devicesMutable.value.busy) return
        try {
            val hosts = ConnectClient.discover(excludeHostId = connectServer.currentHostId(), extraTargets = knownHostIps.toList())
            hosts.forEach { h -> h.address.substringBefore(':').takeIf { it.isNotBlank() }?.let(knownHostIps::add) }
            val pairedHosts = hosts.mapNotNull { host -> host.id.takeIf { secrets.hasPrivate("desktop.$it") } }.toSet()
            if (!devicesMutable.value.busy && !isRemote()) devicesMutable.update { it.copy(hosts = hosts, pairedHosts = pairedHosts) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Diagnostics.record("connect.discovery.failed", e, includeNetwork = true)
        }
    }
    fun setAllowRemoteHost(enabled: Boolean) {
        preferences.update { it.copy(allowRemoteHost = enabled) }
        if (enabled) connectServer.start() else connectServer.stop()
    }
    fun openHostPairing() {
        if (!preferences.state.value.allowRemoteHost) {
            preferences.update { it.copy(allowRemoteHost = true) }
            connectServer.start()
        }
        connectServer.openPairingWindow()
    }
    fun decideHostPairing(requestId: Long, allow: Boolean) = connectServer.decidePairing(requestId, allow)

    fun ltCreateRoom(username: String, customServer: String? = null) = listenTogetherController.createRoom(username, customServer)
    fun ltJoinRoom(inviteCode: String, username: String) = listenTogetherController.joinRoom(inviteCode, username)
    fun ltLeaveRoom() = listenTogetherController.leaveRoom()
    fun ltApproveJoin(userId: String) = listenTogetherController.approveJoin(userId)
    fun ltRejectJoin(userId: String) = listenTogetherController.rejectJoin(userId)
    fun ltKickUser(userId: String) = listenTogetherController.kickUser(userId)
    fun ltTransferHost(userId: String) = listenTogetherController.transferHost(userId)
    fun ltSetAutoApprove(enabled: Boolean) = listenTogetherController.setAutoApprove(enabled)
    fun ltSetSyncVolume(enabled: Boolean) = listenTogetherController.setSyncVolume(enabled)
    fun ltRequestSync() = listenTogetherController.requestSync()
    fun ltSuggestCurrent() {
        val cur = state.value.current ?: return
        if (!cur.id.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        listenTogetherController.suggestTrack(
            LtTrackInfo(cur.id, cur.title, cur.artist, durationMs = state.value.duration, thumbnail = cur.artwork)
        )
    }
    fun ltApproveSuggestion(suggestionId: String) {
        val track = listenTogetherController.approveSuggestion(suggestionId) ?: return
        val art = track.thumbnail.ifBlank { "https://i.ytimg.com/vi/${track.id}/hqdefault.jpg" }
        enqueueNext(Track(track.id, track.title.ifBlank { track.id }, track.artist, art))
    }
    fun ltRejectSuggestion(suggestionId: String) = listenTogetherController.rejectSuggestion(suggestionId)

    private fun broadcastListenTogetherFull(action: String) {
        val cur = state.value
        val track = cur.current ?: return
        if (!track.id.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        val now = android.os.SystemClock.elapsedRealtime()
        val pos = if (cur.playing && cur.sampledAt > 0L) {
            (cur.position + ((now - cur.sampledAt) * cur.playbackRate).toLong()).coerceAtLeast(0L)
        } else cur.position
        val info = LtTrackInfo(track.id, track.title, track.artist, durationMs = cur.duration, thumbnail = track.artwork)
        val queueInfo = cur.queue.take(200).filter { it.id.matches(Regex("[A-Za-z0-9_-]{11}")) }
            .map { LtTrackInfo(it.id, it.title, it.artist, thumbnail = it.artwork) }
        listenTogetherController.sendPlaybackAction(action, track.id, pos, info, queueInfo, cur.volume)
        if (!cur.playing && action == "change_track") {
            listenTogetherController.sendPlaybackAction("pause", track.id, pos)
        }
    }

    private suspend fun applyListenTogetherSync(cmd: LtSyncCommand) = withContext(Dispatchers.Main) {
        if (isRemote()) return@withContext
        val p = controller ?: return@withContext
        suppressLtHostUntil = android.os.SystemClock.elapsedRealtime() + 2000L
        if (listenTogether.value.syncVolume) {
            phoneVolume(cmd.volume)
        }
        val currentId = p.currentMediaItem?.mediaId
        if (cmd.trackId.matches(Regex("[A-Za-z0-9_-]{11}")) && currentId != cmd.trackId) {
            val info = cmd.trackInfo
            val title = info?.title?.ifBlank { null } ?: cmd.trackId
            val artist = info?.artist.orEmpty()
            val art = info?.thumbnail?.ifBlank { null } ?: "https://i.ytimg.com/vi/${cmd.trackId}/hqdefault.jpg"
            val track = Track(cmd.trackId, title, artist, art)
            val targetPos = cmd.positionMs.coerceAtLeast(0L)
            p.setMediaItems(listOf(track.mediaItem()), 0, targetPos)
            p.prepare()
            if (cmd.isPlaying) p.play() else p.pause()
            listenTogetherController.sendBufferReady(cmd.trackId)
            sync(refreshQueue = true)
            viewModelScope.launch {
                delay(250)
                sync(refreshQueue = true)
                delay(500)
                sync()
            }
            return@withContext
        }
        if (cmd.action == "pause" || (cmd.action != "seek" && !cmd.isPlaying && (p.isPlaying || p.playWhenReady))) p.pause()
        else if ((cmd.action == "play" || cmd.isPlaying) && (!p.isPlaying || !p.playWhenReady)) {
            if (p.playerError != null || (p.playbackState == Player.STATE_IDLE && p.mediaItemCount > 0)) p.prepare()
            p.play()
        }
        val targetPos = cmd.positionMs.coerceAtLeast(0L)
        val diff = kotlin.math.abs(p.currentPosition.coerceAtLeast(0L) - targetPos)
        if (diff > 350L) {
            p.seekTo(targetPos)
            mutable.update {
                it.copy(
                    playing = cmd.isPlaying,
                    position = targetPos,
                    sampledAt = android.os.SystemClock.elapsedRealtime(),
                )
            }
        } else {
            sync()
        }
        viewModelScope.launch {
            delay(250)
            sync()
            delay(500)
            sync()
        }
    }

    private suspend fun fetchTrackMeta(id: String): Track {
        val fallback = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = java.net.URL("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$id&format=json")
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 3000; conn.readTimeout = 3000
                try {
                    val body = conn.inputStream.bufferedReader().readText()
                    val j = JSONObject(body)
                    Track(id, j.optString("title", id).ifBlank { id }, j.optString("author_name", ""), fallback)
                } finally { conn.disconnect() }
            }.getOrElse { Track(id, id, "", fallback) }
        }
    }

    private suspend fun executeHostCommand(action: String, id: String?, value: Long?, context: String?): JSONObject {
        if (isRemote()) error("本机正在遥控其他设备，请先断开")
        val videoRe = Regex("[A-Za-z0-9_-]{11}")
        val incoming = mutableListOf<Track>()
        var selected = -1
        if (action == "receive" && context != null) {
            val items = JSONObject(context).getJSONArray("items")
            require(items.length() <= 150)
            for (i in 0 until items.length()) {
                val row = items.getJSONObject(i)
                val video = row.optString("id")
                if (!videoRe.matches(video)) continue
                if (row.optBoolean("selected") && video == id) selected = incoming.size
                incoming.add(Track(video, row.optString("title").take(180), row.optString("artist").take(160),
                    "https://i.ytimg.com/vi/$video/hqdefault.jpg"))
            }
        }
        val resolvedTrack = incoming.getOrNull(selected) ?: if (action in setOf("play-track", "receive", "queue-add", "queue-add-next") && id != null && videoRe.matches(id)) {
            fetchTrackMeta(id)
        } else null

        return withContext(Dispatchers.Main) {
            val p = controller ?: error("播放器尚未就绪")
            when (action) {
                "status" -> {}
                "play" -> if (p.playWhenReady) p.pause() else p.play()
                "resume" -> p.play()
                "pause" -> p.pause()
                "next" -> p.seekToNextMediaItem()
                "previous" -> p.seekToPrevious()
                "seek" -> value?.let { p.seekTo(it.coerceAtLeast(0L)) }
                "volume-set" -> value?.let { phoneVolume((it.coerceIn(0L, 100L)) / 100f) }
                "queue-shuffle" -> { p.shuffleModeEnabled = !p.shuffleModeEnabled }
                "queue-repeat" -> {
                    p.repeatMode = when (p.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
                "release" -> {
                    val curId = p.currentMediaItem?.mediaId
                    check(id != null && curId == id) { "当前播放歌曲已切换" }
                    val wasPlaying = p.isPlaying
                    p.pause()
                    sync()
                    return@withContext localSnapshotJson().put("wasPlaying", wasPlaying)
                }
                "queue" -> {
                    val items = org.json.JSONArray()
                    for (i in 0 until p.mediaItemCount) {
                        val m = p.getMediaItemAt(i)
                        items.put(JSONObject()
                            .put("id", m.mediaId)
                            .put("title", m.mediaMetadata.title?.toString().orEmpty())
                            .put("artist", m.mediaMetadata.artist?.toString().orEmpty())
                            .put("index", i)
                            .put("selected", i == p.currentMediaItemIndex))
                    }
                    val repMode = when (p.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "one"
                        Player.REPEAT_MODE_ALL -> "all"
                        else -> "off"
                    }
                    return@withContext JSONObject()
                        .put("items", items)
                        .put("options", JSONObject()
                            .put("shuffle", JSONObject().put("pressed", p.shuffleModeEnabled))
                            .put("repeat", JSONObject().put("pressed", repMode != "off").put("mode", repMode)))
                }
                "queue-play" -> {
                    val idx = value?.toInt() ?: -1
                    check(idx in 0 until p.mediaItemCount && (id == null || p.getMediaItemAt(idx).mediaId == id)) { "队列已更新" }
                    p.seekToDefaultPosition(idx)
                    p.prepare()
                    p.play()
                }
                "queue-add" -> {
                    val t = resolvedTrack ?: error("无效歌曲")
                    enqueueAppend(t)
                }
                "queue-add-next" -> {
                    val t = resolvedTrack ?: error("无效歌曲")
                    enqueueNext(t)
                }
                "play-track", "receive" -> {
                    val t = resolvedTrack ?: error("无效歌曲")
                    p.setMediaItems(if (selected >= 0) incoming.map { it.mediaItem() } else listOf(t.mediaItem()),
                        selected.coerceAtLeast(0), (value ?: 0L).coerceAtLeast(0L))
                    p.prepare()
                    p.play()
                    sync(refreshQueue = true)
                    if (action == "receive") {
                        val ready = withTimeoutOrNull(25_000L) {
                            while (!p.isPlaying && p.playerError == null && p.currentMediaItem?.mediaId == t.id && p.playWhenReady) delay(80)
                            p.isPlaying && p.currentMediaItem?.mediaId == t.id
                        } == true
                        if (!ready && p.currentMediaItem?.mediaId == t.id) p.pause()
                        check(ready) { "手机尚未开始播放" }
                    }
                    return@withContext localSnapshotJson()
                }
                else -> error("手机端暂不支持此指令: $action")
            }
            sync()
            localSnapshotJson()
        }
    }

    private fun localSnapshotJson(): JSONObject {
        val p = controller
        val item = p?.currentMediaItem
        val dur = p?.duration?.coerceAtLeast(0L) ?: 0L
        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val playing = p?.isPlaying ?: false
        val vol = ((p?.volume ?: preferences.state.value.phoneVolume) * 100f).toInt().coerceIn(0, 100)
        return JSONObject()
            .put("handoffQueue", true)
            .put("id", item?.mediaId.orEmpty())
            .put("title", item?.mediaMetadata?.title?.toString().orEmpty())
            .put("artist", item?.mediaMetadata?.artist?.toString().orEmpty())
            .put("playing", playing)
            .put("wasPlaying", playing)
            .put("volume", vol)
            .put("positionMs", pos)
            .put("durationMs", dur)
    }
    fun pairWithPin(pin: String) {
        val clean = pin.filter(Char::isDigit).take(6)
        if (clean.length != 6 || devicesMutable.value.busy || devicesMutable.value.connected != null) return
        viewModelScope.launch {
            var target = devicesMutable.value.hosts.firstOrNull { it.pairing } ?: devicesMutable.value.hosts.firstOrNull()
            if (target == null) {
                discover()
                target = devicesMutable.value.hosts.firstOrNull { it.pairing } ?: devicesMutable.value.hosts.firstOrNull()
            }
            if (target == null) {
                devicesMutable.update { it.copy(error = "未找到开放配对的电脑，请确认同一 Wi-Fi 或先输入电脑 IP 直连") }
                return@launch
            }
            pair(target, clean)
        }
    }

    fun pair(host: DesktopHost, pin: String? = null) {
        if (devicesMutable.value.busy || devicesMutable.value.connected != null) return
        val pairingGeneration = ++remoteGeneration
        pairingJob = viewModelScope.launch {
            devicesMutable.update { it.copy(busy = true, error = null) }
            try {
                val saved = withContext(Dispatchers.IO) {
                    secrets.getPrivate("desktop.${host.id}")?.let { saved ->
                        runCatching { DesktopBinding(host.id, saved.getString("peer"), Base64.decode(saved.getString("key"), Base64.NO_WRAP)) }.getOrNull()
                    }
                }
                suspend fun approvePairing() = ConnectClient.pair(host, pin) { code ->
                    devicesMutable.update { it.copy(code = code) }
                }
                if (saved == null && !host.pairing) {
                    devicesMutable.update { it.copy(error = "请先在电脑上点击「生成配对码 (90秒)」") }
                    return@launch
                }
                var credentials = saved ?: approvePairing()
                val snapshot = try {
                    ConnectClient.command(host, credentials, "status")
                } catch (e: DesktopHttpException) {
                    if (saved == null || e.status != 401 || !host.pairing) throw e
                    credentials = approvePairing()
                    ConnectClient.command(host, credentials, "status")
                }
                withContext(Dispatchers.IO) { secrets.putPrivate("desktop.${host.id}", JSONObject().put("peer", credentials.peer).put("key", Base64.encodeToString(credentials.secret, Base64.NO_WRAP))) }
                desk.presence.remote = true
                controller?.pause()
                binding = credentials
                desk.presence.associate(host, credentials)
                devicesMutable.update { it.copy(connected = host, code = null, pairedHosts = it.pairedHosts + host.id) }
                applyRemote(snapshot)
                startDesktopLyricsSync(automatic = true)
                try { applyRemote(ConnectClient.command(host, credentials, "queue")) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Diagnostics.record("connect.queue.failed", e) }
                remoteWatch?.cancel()
                remoteWatch = viewModelScope.launch {
                    var failures = 0
                    var unauthorized = false
                    while (isActive) {
                        val pollMs = when {
                            unauthorized -> 15_000L
                            failures > 0 -> (2000L * failures.coerceAtMost(5)).coerceAtMost(10_000L)
                            !foreground -> 4500L
                            else -> 1000L
                        }
                        delay(pollMs)
                        if (devicesMutable.value.busy) continue
                        val generation = remoteGeneration
                        val currentHost = devicesMutable.value.connected ?: break
                        try {
                            val status = ConnectClient.command(currentHost, credentials, "status")
                            if (generation == remoteGeneration && !devicesMutable.value.busy) {
                                val recovered = failures > 0
                                failures = 0
                                unauthorized = false
                                applyRemote(status)
                                val current = state.value
                                if (current.desktopLyricsEnabled && status.has("lyricsRevision") &&
                                    status.optLong("lyricsRevision") != current.desktopLyricRevision)
                                    current.current?.id?.let { id ->
                                        try { refreshDesktopLyrics(id) }
                                        catch (error: CancellationException) { throw error }
                                        catch (_: Exception) { /* Retry on the next status update. */ }
                                    }
                                devicesMutable.update { it.copy(connectionWarning = null) }
                                if (recovered) startDesktopLyricsSync(automatic = true)
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            if (generation != remoteGeneration || devicesMutable.value.busy) continue
                            failures++
                            val status = (e as? DesktopHttpException)?.status
                            Diagnostics.record(if (status == null) "connect.status.failed" else "connect.status.http.$status", e)
                            if (status == 401) {
                                unauthorized = true
                                devicesMutable.update {
                                    it.copy(connectionWarning = "电脑拒绝了已保存的配对，请到设备页断开后重新连接")
                                }
                                continue
                            }
                            val discovered = try {
                                ConnectClient.discover(excludeHostId = connectServer.currentHostId(), extraTargets = knownHostIps.toList()).firstOrNull { it.id == currentHost.id }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { null }
                            if (generation != remoteGeneration || devicesMutable.value.busy) continue
                            if (discovered != null && discovered.address != currentHost.address) {
                                failures = 0
                                knownHostIps.add(discovered.address.substringBefore(':'))
                                devicesMutable.update { it.copy(connected = discovered, connectionWarning = null) }
                                desk.presence.associate(discovered, credentials)
                                continue
                            }
                            if (failures >= 2) {
                                devicesMutable.update {
                                    it.copy(connectionWarning = "电脑未响应，正在重新查找设备…")
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Diagnostics.record("connect.pair.failed", e)
                val status = (e as? DesktopHttpException)?.status
                devicesMutable.update { it.copy(error = if (status == 401) "配对已失效，请在电脑端开启配对再连接"
                    else "配对未完成。请核对电脑上的六位数字并允许连接。", code = null) }
            }
            finally { if (pairingGeneration == remoteGeneration) devicesMutable.update { it.copy(busy = false) } }
        }
    }
    fun disconnect() {
        remoteGeneration++
        pairingJob?.cancel()
        remoteWatch?.cancel()
        desktopLyricsSyncJob?.cancel()
        desktopLyricsSyncGeneration++
        desktopLyricsSyncJob = null
        desktopLyricsSyncMutable.value = DesktopLyricsSyncState()
        remoteActionJob?.cancel()
        remoteActionJob = null
        remoteQueueJob?.cancel()
        remoteQueueJob = null
        queuedRemoteTrack = null
        desk.presence.remote = false
        binding = null
        usePhoneLyrics()
        devicesMutable.update { DevicesState(hosts = it.hosts, pairedHosts = it.pairedHosts) }
        sync(true)
    }

    fun transferToDesktop() {
        val player = controller ?: return
        val id = player.currentMediaItem?.mediaId ?: return
        handoff {
            val queue = if (desktopCommand("status").optBoolean("handoffQueue")) {
                val rows = org.json.JSONArray()
                val start = (player.currentMediaItemIndex - 50).coerceAtLeast(0)
                for (i in start until minOf(start + 150, player.mediaItemCount)) {
                    val m = player.getMediaItemAt(i)
                    if (!m.mediaId.matches(Regex("[A-Za-z0-9_-]{11}"))) continue
                    rows.put(JSONObject().put("id", m.mediaId).put("title", m.mediaMetadata.title?.toString().orEmpty().take(120))
                        .put("artist", m.mediaMetadata.artist?.toString().orEmpty().take(100)).put("selected", i == player.currentMediaItemIndex))
                }
                JSONObject().put("items",rows).toString()
            } else null
            check(player.currentMediaItem?.mediaId == id)
            val received = desktopCommand("receive", id, player.currentPosition.coerceIn(0L, 86_400_000L), queue)
            check(received.optString("id") == id && received.optBoolean("playing"))
            check(player.currentMediaItem?.mediaId == id)
            player.pause()
            applyRemote(received)
            refreshRemoteQueueAfterHandoff()
        }
    }

    private suspend fun refreshRemoteQueueAfterHandoff() {
        try { applyRemote(desktopCommand("queue")) }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { /* The destination is already playing. */ }
    }

    fun transferToPhone() {
        val player = controller ?: return
        val track = state.value.current ?: return
        handoff {
            val status = desktopCommand("status")
            check(status.optString("id") == track.id && !status.optBoolean("ad"))
            val queue = try { RemoteQueue.parse(desktopCommand("queue").toString()) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { RemoteQueue(emptyList(), null, null) }
            val lyricCandidate = withTimeoutOrNull(2_000) {
                try {
                    val raw = desktopCommand("lyrics-current", track.id).optJSONObject("document")?.toString()
                    if (raw == null) null else {
                        val key = java.security.MessageDigest.getInstance("SHA-256")
                            .digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
                        app.ytmdesk.android.lyrics.LyricsSources.candidate("pc-cache:$key", raw, "")?.copy(pinned = true)
                    }
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) { null }
            }
            val ordered = queue.entries.sortedBy { it.index }
            val selected = ordered.indexOfFirst { it.selected && it.track.id == track.id }
                .takeIf { it >= 0 } ?: ordered.indexOfFirst { it.track.id == track.id }
            val tracks = if (selected >= 0) ordered.map { it.track } else listOf(track)
            val index = selected.coerceAtLeast(0)
            val previous = (0 until player.mediaItemCount).map(player::getMediaItemAt)
            val previousIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            val previousPosition = player.currentPosition.coerceAtLeast(0)
            var committed = false
            try {
                player.pause()
                player.setMediaItems(tracks.map { it.mediaItem() }, index, status.optLong("positionMs").coerceAtLeast(0))
                player.prepare()
                val ready = withTimeoutOrNull(26_000) {
                    while (player.currentMediaItem?.mediaId != track.id || player.playbackState != Player.STATE_READY) {
                        check(player.playerError == null)
                        delay(100)
                    }
                    true
                } == true
                check(ready)
                val released = desktopCommand("release", track.id)
                val position = released.optLong("positionMs", -1L).takeIf { it >= 0 }
                    ?: status.optLong("positionMs").coerceAtLeast(0)
                player.seekTo(index, position)
                queue.shuffle?.let { player.shuffleModeEnabled = it }
                queue.repeat?.let { player.repeatMode = it }
                if (released.optBoolean("wasPlaying", status.optBoolean("playing"))) player.play()
                committed = true
                pendingHandoffLyrics = lyricCandidate?.let { track.id to it }
                disconnect()
                if (lyricCandidate != null && state.value.current?.id == track.id) {
                    mutable.update {
                        it.copy(lyrics = lyricCandidate.lyrics, selectedSource = lyricCandidate.key,
                            activeLyricService = lyricCandidate.service,
                            candidates = lyricsRepository.sorted(listOf(lyricCandidate) + it.candidates.filterNot { row ->
                                row.key == lyricCandidate.key
                            }))
                    }
                }
            } finally {
                if (!committed && isRemote()) {
                    if (previous.isEmpty()) player.clearMediaItems()
                    else player.setMediaItems(previous, previousIndex.coerceAtMost(previous.lastIndex), previousPosition)
                }
            }
        }
    }

    private fun handoff(transfer: suspend () -> Unit) {
        if (!isRemote() || devicesMutable.value.busy) return
        val generation = ++remoteGeneration
        devicesMutable.update { it.copy(busy = true, error = null) }
        remoteActionJob = viewModelScope.launch {
            try { transfer() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                Diagnostics.record("connect.handoff.failed", error)
                if (generation == remoteGeneration) devicesMutable.update { it.copy(error = "接续播放失败，请检查两台设备的播放状态。") }
            } finally {
                if (generation == remoteGeneration) devicesMutable.update { it.copy(busy = false) }
            }
        }
    }
    private suspend fun desktopCommand(action: String, id: String? = null, value: Long? = null, context: String? = null): JSONObject {
        val host = checkNotNull(devicesMutable.value.connected)
        val credentials = checkNotNull(binding)
        val result = ConnectClient.command(host, credentials, action, id, value, context)
        check(devicesMutable.value.connected?.id == host.id && binding === credentials)
        return result
    }
    internal suspend fun desktopSources(id: String, wait: Boolean = false) =
        desktopCommand("lyrics-sources", id, if (wait) 1 else 0)

    internal suspend fun selectDesktopLyrics(id: String, key: String?, select: Boolean = true) {
        if (select) desktopCommand("lyrics-select", id, context = key)
        check(state.value.current?.id == id && state.value.remotePlayback)
        mutable.update { it.copy(desktopLyrics = null, desktopLyricsEnabled = true,
            desktopLyricKey = key, desktopLyricRevision = -1) }
        refreshDesktopLyrics(id)
    }

    internal fun usePhoneLyrics() {
        mutable.update { it.copy(desktopLyricsEnabled = false, desktopLyrics = null,
            desktopLyricKey = null, desktopLyricRevision = -1) }
    }

    private suspend fun refreshDesktopLyrics(id: String) {
        val result = desktopCommand("lyrics-current", id)
        val document = result.optJSONObject("document")
        val lyrics = document?.let {
            withContext(Dispatchers.Default) {
                app.ytmdesk.android.lyrics.DesktopLyrics.decode(
                    kotlinx.serialization.json.Json.parseToJsonElement(it.toString()) as kotlinx.serialization.json.JsonObject, id)
            }
        }
        mutable.update { current ->
            if (current.current?.id == id && current.desktopLyricsEnabled && (lyrics != null || !result.optBoolean("pending")))
                current.copy(desktopLyrics = lyrics, desktopLyricKey = result.optString("selected").ifBlank { null },
                    desktopLyricRevision = result.optLong("revision", -1))
            else current
        }
    }

    internal fun setAutomaticDesktopLyricsSync(enabled: Boolean) {
        preferences.update { it.copy(autoDesktopLyricsSync = enabled) }
        if (enabled) startDesktopLyricsSync(automatic = true)
        else if (automaticLyricsSync) {
            desktopLyricsSyncGeneration++
            desktopLyricsSyncJob?.cancel()
            desktopLyricsSyncJob = null
            desktopLyricsSyncMutable.value = DesktopLyricsSyncState()
        }
    }

    internal fun setShareMobileLibrary(enabled: Boolean) {
        preferences.update { it.copy(shareMobileLibrary = enabled) }
        if (enabled) startDesktopLyricsSync(automatic = true)
    }
    internal fun syncDesktopLyrics() = startDesktopLyricsSync(automatic = false)

    private fun startDesktopLyricsSync(automatic: Boolean) {
        if (automatic && !preferences.state.value.autoDesktopLyricsSync) return
        if (desktopLyricsSyncJob?.isActive == true) return
        val hostId = devicesMutable.value.connected?.id ?: return
        val peer = binding ?: return
        val generation = ++desktopLyricsSyncGeneration
        automaticLyricsSync = automatic
        desktopLyricsSyncMutable.value = DesktopLyricsSyncState(true, "正在检查电脑歌词缓存…")
        desktopLyricsSyncJob = viewModelScope.launch {
            val updated = mutableSetOf<String>()
            try {
                var uploaded = 0
                var pushFailed = false
                if (preferences.state.value.shareMobileLibrary) {
                    suspend fun paired(action: String, id: String? = null, data: String? = null): JSONObject {
                        val host = devices.first { !it.busy || it.connected?.id != hostId }.connected
                        if (host == null || host.id != hostId || binding !== peer || !preferences.state.value.shareMobileLibrary)
                            throw CancellationException("Peer changed")
                        return ConnectClient.command(host, peer, action, id, context = data)
                    }
                    try {
                        check(paired("status").optBoolean("librarySync"))
                        val songs = paired("favorites-sync", data = LibrarySync.favorites(preferences.state.value.pinnedShortcuts)).getJSONArray("items")
                        preferences.update { cur -> cur.copy(pinnedShortcuts = LibrarySync.merge(cur.pinnedShortcuts, songs)) }
                        uploaded = LibrarySync.upload(desk,hostId) { id,data -> paired("lyrics-put",id,data) }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { pushFailed = true; Diagnostics.record("connect.library.upload.failed", e) }
                }
                val result = DesktopCacheSync(desk.filesDir).sync(
                    request = { action, id ->
                        val ready = devices.first { !it.busy || it.connected?.id != hostId }
                        val host = ready.connected ?: throw CancellationException("Desktop disconnected")
                        if (host.id != hostId || binding !== peer) throw CancellationException("Desktop changed")
                        ConnectClient.command(host, peer, action, id)
                    },
                    savedTrack = { updated += it },
                    progress = { progress ->
                        if (generation == desktopLyricsSyncGeneration)
                            desktopLyricsSyncMutable.value = DesktopLyricsSyncState(true,
                                "已检查 ${progress.checked} 份 · 已同步 ${progress.saved} 份")
                    }
                )
                val message = when {
                    result.skipped > 0 -> "已同步 ${result.saved} 份歌词 · ${result.skipped} 份暂未同步"
                    result.saved > 0 -> "已同步 ${result.saved} 份歌词"
                    result.checked == 0 -> "电脑还没有可同步的歌词缓存"
                    else -> "歌词缓存已是最新"
                }
                if (generation == desktopLyricsSyncGeneration) desktopLyricsSyncMutable.value = DesktopLyricsSyncState(message = message + if (pushFailed) " · 手机上传未完成" else if (uploaded > 0) " · 上传 $uploaded 份" else "")
            } catch (error: CancellationException) {
                if (generation == desktopLyricsSyncGeneration) desktopLyricsSyncMutable.value = DesktopLyricsSyncState()
                throw error
            } catch (error: Exception) {
                Diagnostics.record("connect.lyrics_cache.failed", error)
                if (generation == desktopLyricsSyncGeneration)
                    desktopLyricsSyncMutable.value = DesktopLyricsSyncState(message =
                        "歌词同步中断 · 已保存 ${updated.size} 首歌曲的更新，可重新同步")
            } finally {
                if (generation == desktopLyricsSyncGeneration && state.value.current?.id in updated) retryLyrics()
            }
        }
    }

    fun refreshRemoteQueue() {
        val host = devicesMutable.value.connected ?: return
        val credentials = binding ?: return
        remoteQueueJob?.cancel()
        remoteQueueJob = viewModelScope.launch {
            val started = System.nanoTime()
            try {
                val response = ConnectClient.command(host, credentials, "queue")
                Diagnostics.record("connect.command.ok", operation = "queue", elapsedMs = (System.nanoTime() - started) / 1_000_000)
                if (devicesMutable.value.connected?.id == host.id) applyRemote(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diagnostics.record("connect.command.failed", e, operation = "queue",
                    elapsedMs = (System.nanoTime() - started) / 1_000_000, includeNetwork = true)
            }
        }
    }
    fun playRemoteQueue(entry: RemoteQueueEntry) { remoteCommand("queue-play", id = entry.track.id, value = entry.index.toLong()) }
    private fun remoteCommand(action: String, id: String? = null, value: Long? = null) {
        if (devicesMutable.value.connected == null) return
        val credentials = binding ?: return
        val requested = RemoteAction(action, id, value)
        if (requested.selectsTrack && remoteActionJob?.isActive == true) {
            queuedRemoteTrack = requested
            devicesMutable.update { it.copy(selectingTrack = true) }
            return
        }
        if (devicesMutable.value.busy) return
        val generation = ++remoteGeneration
        devicesMutable.update { it.copy(busy = true, selectingTrack = requested.selectsTrack, error = null) }
        remoteActionJob = viewModelScope.launch {
            var next: RemoteAction? = requested
            try {
                while (next != null && generation == remoteGeneration) {
                    val command = next
                    val host = devicesMutable.value.connected ?: break
                    val started = System.nanoTime()
                    try {
                        val response = try {
                            ConnectClient.command(host, credentials, command.action, command.id, command.value)
                        } catch (firstErr: Exception) {
                            if (firstErr is CancellationException || (firstErr as? DesktopHttpException)?.status == 401) throw firstErr
                            val refreshed = ConnectClient.discover(
                                excludeHostId = connectServer.currentHostId(),
                                extraTargets = knownHostIps.toList(),
                            ).firstOrNull { it.id == host.id }
                            if (refreshed != null && refreshed.address != host.address && generation == remoteGeneration) {
                                knownHostIps.add(refreshed.address.substringBefore(':'))
                                devicesMutable.update { it.copy(connected = refreshed) }
                                desk.presence.associate(refreshed, credentials)
                                ConnectClient.command(refreshed, credentials, command.action, command.id, command.value)
                            } else {
                                throw firstErr
                            }
                        }
                        Diagnostics.record("connect.command.ok", operation = command.action, elapsedMs = (System.nanoTime() - started) / 1_000_000)
                        if (generation == remoteGeneration && queuedRemoteTrack == null) {
                            if (command.selectsTrack && (response.optString("id") != command.id || !response.optBoolean("playing")))
                                devicesMutable.update { it.copy(error = "电脑尚未确认这首歌已开始播放") }
                            applyRemote(response)
                            devicesMutable.update { it.copy(connectionWarning = null) }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        Diagnostics.record("connect.command.failed", e, operation = command.action,
                            elapsedMs = (System.nanoTime() - started) / 1_000_000, includeNetwork = true)
                        if (generation == remoteGeneration && queuedRemoteTrack == null) {
                            val confirmed = if (command.selectsTrack) try {
                                val status = ConnectClient.command(host, credentials, "status")
                                if (generation == remoteGeneration && queuedRemoteTrack == null) applyRemote(status)
                                status.optString("id") == command.id && status.optBoolean("playing")
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { false } else false
                            if (!confirmed && generation == remoteGeneration && queuedRemoteTrack == null)
                                devicesMutable.update { it.copy(error = "电脑操作未确认，请检查电脑的播放状态") }
                        }
                    }
                    next = queuedRemoteTrack
                    queuedRemoteTrack = null
                }
            } finally {
                if (generation == remoteGeneration)
                    devicesMutable.update { it.copy(busy = false, selectingTrack = false) }
            }
        }
    }
    private var lastRemoteQueueRevision = ""
    private fun applyRemote(snapshot: JSONObject) {
        if (snapshot.has("items")) {
            val result = RemoteQueue.parse(snapshot.toString())
            devicesMutable.update { it.copy(queue = result.entries) }
            mutable.update { it.copy(shuffle = result.shuffle ?: it.shuffle, repeat = result.repeat ?: it.repeat) }
            return
        }
        val id = snapshot.optString("id")
        val track = if (id.matches(Regex("[A-Za-z0-9_-]{11}"))) Track(id, snapshot.optString("title"), snapshot.optString("artist"), "https://i.ytimg.com/vi/$id/hqdefault.jpg") else null
        val trackChanged = mutable.value.current?.id != id
        mutable.update { prev ->
            val same = prev.current?.id == id
            prev.copy(
                queue = listOfNotNull(track), index = if (track == null) -1 else 0,
                lyrics = if (same) prev.lyrics else null,
                candidates = if (same) prev.candidates else emptyList(),
                sourceStatus = if (same) prev.sourceStatus else emptyMap(),
                selectedSource = if (same) prev.selectedSource else null,
                activeLyricService = if (same) prev.activeLyricService else null,
                lyricsLoading = if (same) prev.lyricsLoading else track != null,
                lyricsError = if (same) prev.lyricsError else null,
                desktopLyrics = prev.desktopLyrics.takeIf { same },
                desktopLyricKey = prev.desktopLyricKey.takeIf { same },
                desktopLyricRevision = if (same) prev.desktopLyricRevision else -1,
                playing = snapshot.optBoolean("playing"), volume = snapshot.optInt("volume", 100).coerceIn(0, 100) / 100f,
                position = snapshot.optLong("positionMs").coerceAtLeast(0), duration = snapshot.optLong("durationMs").coerceAtLeast(0),
                sampledAt = android.os.SystemClock.elapsedRealtime(), nextLyricTrack = null,
                remoteQuality = snapshot.optJSONObject("quality")?.let { q ->
                    app.ytmdesk.android.playback.AudioQuality(id, q.optString("codec"), q.optInt("bitrate"), q.optInt("sampleRate"), q.optInt("channels"))
                },
                playbackRate = snapshot.optDouble("rate", 1.0).takeIf { it in 0.25..4.0 } ?: 1.0, remotePlayback = true,
                buffering = false, resolvingAudio = false, playbackError = null,
            )
        }
        val revision = snapshot.optString("queueRevision")
        if ((trackChanged || revision != lastRemoteQueueRevision || devicesMutable.value.queue.isEmpty()) && remoteQueueJob?.isActive != true) {
            lastRemoteQueueRevision = revision
            refreshRemoteQueue()
        }
    }
    private suspend fun fetchLyrics(track: Track, saveResult: Boolean) {
        try {
            mutable.update { it.copy(lyricsLoading = true, lyricsError = null) }
            fun duration(current: DeskState) = (current.duration / 1000)
                .takeIf { current.current?.id == track.id && it in 1..3600 }?.toInt()
            lyricsRepository.discover(track, gateway, duration(state.value) ?: 0, saveResult,
                awaitDuration = { timeout -> withTimeoutOrNull(timeout) {
                    state.map(::duration).filterNotNull().first()
                } },
                offlineOnly = state.value.isOffline) { candidates, statuses ->
                if (mutable.value.current?.id == track.id) mutable.update { current ->
                    val pin = current.selectedSource ?: candidates.firstOrNull { it.pinned }?.key
                    val available = lyricsRepository.sorted(mergeDiscoveredLyrics(current.candidates, candidates,
                        disabledLyricSources.value, pin))
                    val selected = if (pin != null) available.find { it.key == pin } else available.firstOrNull()
                    current.copy(candidates = available, sourceStatus = statuses, selectedSource = pin,
                        lyrics = selected?.lyrics ?: current.lyrics, activeLyricService = selected?.service ?: current.activeLyricService)
                }
            }
            if (mutable.value.current?.id == track.id) mutable.update { it.copy(lyricsLoading = false) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Diagnostics.record("lyrics.failed", e); if (mutable.value.current?.id == track.id) mutable.update { it.copy(lyricsLoading = false, lyricsError = "歌词加载失败，可重试或导入本地歌词") } }
    }
    fun importLyrics(id: String, uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use { stream ->
                        val bytes = stream.readLimited(2_000_000)
                        val text = bytes.toString(Charsets.UTF_8)
                        require('\uFFFD' !in text)
                        require(app.ytmdesk.android.lyrics.LrcParser.parse(text, "").lines.isNotEmpty())
                        text
                    }
                }
                lyricsRepository.save(id, raw, track = state.value.current?.takeIf { it.id == id })
                mutable.value.current?.takeIf { it.id == id }?.let { mutable.update { current -> current.copy(selectedSource = "saved") }; startLyrics(it) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(lyricsError = "导入失败，请选择有效的 UTF-8 LRC 文件（最大 2 MB）") } }
        }
    }
    internal suspend fun voteLimusicLyric(key: String, vote: String): Boolean =
        lyricsRepository.sources.voteLimusic(key, vote)
    internal suspend fun reportLimusicLyric(key: String, reason: String): Boolean =
        lyricsRepository.sources.reportLimusic(key, reason)
    override fun onCleared() {
        if (networkCallbackRegistered) {
            networkCallbackRegistered = false
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        }
        desk.remoteCommandHandler = null
        desk.remotePlaybackState.value = null
        listenTogetherController.leaveRoom()
        connectServer.stop()
        MediaController.releaseFuture(connection)
    }
}
