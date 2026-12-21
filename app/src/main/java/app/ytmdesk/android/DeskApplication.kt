package app.ytmdesk.android

import android.app.Application
import android.content.ComponentCallbacks2
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import app.ytmdesk.android.account.SessionStore
import app.ytmdesk.android.catalog.BotGuardTokenProvider
import app.ytmdesk.android.catalog.YouTubeGateway
import app.ytmdesk.android.catalog.createYouTubeHttpClient
import app.ytmdesk.android.playback.MusicAdFilter
import app.ytmdesk.android.playback.MusicHaptics
import app.ytmdesk.android.playback.filterMusicAds
import java.io.File

@OptIn(UnstableApi::class)
class DeskApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        app.ytmdesk.android.core.Diagnostics.initialize(this)
        if (preferences.state.value.smartDownloads) app.ytmdesk.android.playback.SmartDownloads.apply(this, true)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.10)
                    .build()
            }
            .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
    }
    internal val adFilter by lazy { MusicAdFilter { preferences.state.value.musicAdFilter } }
    internal val poTokenProvider by lazy { BotGuardTokenProvider(this) }
    internal val playerCache: SimpleCache by lazy {
        val dir = File(cacheDir, "media-cache").apply { mkdirs() }
        SimpleCache(dir, LeastRecentlyUsedCacheEvictor(512L * 1024 * 1024), StandaloneDatabaseProvider(this))
    }
    val gateway by lazy {
        val client = createYouTubeHttpClient { config { filterMusicAds(adFilter) } }
        YouTubeGateway(client, poTokenProvider).also { SessionStore(this).restore(it.api) }
    }
    internal val offline by lazy { app.ytmdesk.android.playback.OfflineLibrary(this, gateway, adFilter, preferences, playerCache) }
    internal val offlineLibrarySnapshot by lazy {
        app.ytmdesk.android.catalog.OfflineLibrarySnapshotStore(File(filesDir, "offline_library_snapshot.json"))
    }
    internal val isOnline = kotlinx.coroutines.flow.MutableStateFlow(true)
    internal val networkTracker = app.ytmdesk.android.core.NetworkQualityTracker()
    internal val networkQuality = kotlinx.coroutines.flow.MutableStateFlow(app.ytmdesk.android.core.NetworkQuality.GOOD)
    internal val offlineToast = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    internal fun isOfflineNow(): Boolean = !isOnline.value || preferences.state.value.offlineMode
    internal fun isWeakNetworkNow(): Boolean =
        !isOfflineNow() && networkQuality.value == app.ytmdesk.android.core.NetworkQuality.POOR

    internal fun reportNetworkSuccess(elapsedMs: Long) {
        networkQuality.value = networkTracker.recordSuccess(elapsedMs)
    }

    internal fun reportNetworkFailure() {
        networkQuality.value = networkTracker.recordFailure()
    }

    internal fun reportPlaybackRebuffer() {
        networkQuality.value = networkTracker.recordRebuffer()
    }

    internal fun isTrackPlayableOffline(trackId: String): Boolean {
        return app.ytmdesk.android.playback.OfflineQueueNavigator.isTrackPlayableOffline(
            trackId = trackId,
            hasOfflineAudio = { offline.audio(it) != null },
            isCached = { id ->
                runCatching {
                    val len = androidx.media3.datasource.cache.ContentMetadata.getContentLength(
                        playerCache.getContentMetadata(id),
                    )
                    len > 0L && playerCache.isCached(id, 0L, len)
                }.getOrDefault(false)
            },
        )
    }

    internal fun resolveCoverUri(trackId: String, remoteUrl: String): String {
        val local = offline.coverFile(trackId)
        if (local != null) return android.net.Uri.fromFile(local).toString()
        return remoteUrl
    }
    internal val localRecap by lazy { app.ytmdesk.android.catalog.LocalRecapStore(this) }
    internal val equalizer by lazy { app.ytmdesk.android.playback.DeskEqualizer(this) }
    internal val musicHaptics by lazy { MusicHaptics(this) }
    internal val presence by lazy { app.ytmdesk.android.connect.DesktopPresence(this) }
    internal val discordAuthorization by lazy { app.ytmdesk.android.connect.DiscordAuthorization() }
    internal val quality = kotlinx.coroutines.flow.MutableStateFlow<app.ytmdesk.android.playback.AudioQuality?>(null)
    internal val resolvedAudio = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    internal val listening by lazy { app.ytmdesk.android.playback.ListeningSync(this) }
    internal val recents by lazy { app.ytmdesk.android.catalog.RecentStore(this) }
    internal val translator by lazy { app.ytmdesk.android.lyrics.LyricTranslator(this) }
    internal val preferences by lazy { DeskPreferences(this) }
    internal val localMusic by lazy { app.ytmdesk.android.playback.LocalMusicLibrary(this, preferences) }
    internal val scheduledPlayback by lazy { app.ytmdesk.android.playback.ScheduledPlayback(this) }
    internal val floatingState = kotlinx.coroutines.flow.MutableStateFlow(app.ytmdesk.android.ui.FloatingSnapshot())
    internal val appForeground = kotlinx.coroutines.flow.MutableStateFlow(false)
    internal val spectrumBands = kotlinx.coroutines.flow.MutableStateFlow(FloatArray(24))
    internal val spectrumListeners = java.util.concurrent.atomic.AtomicInteger(0)
    internal val remotePlaybackState = kotlinx.coroutines.flow.MutableStateFlow<app.ytmdesk.android.playback.RemotePlaybackSnapshot?>(null)
    @Volatile
    internal var remoteCommandHandler: ((command: String, value: Long?) -> Unit)? = null
}
