package app.ytmdesk.android.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.ytmdesk.android.R
import app.ytmdesk.android.ui.FloatingOverlayService
import com.google.common.util.concurrent.Futures
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.common.PlaybackParameters
import android.media.audiofx.PresetReverb
import kotlin.math.pow
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.common.util.UnstableApi
import app.ytmdesk.android.DeskApplication
import app.ytmdesk.android.MainActivity
import app.ytmdesk.android.catalog.Track
import com.google.common.util.concurrent.ListenableFuture
import com.metrolist.innertubex.extraction.ExtractedStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.common.Format
import androidx.media3.common.Player
import app.ytmdesk.android.core.Diagnostics
import app.ytmdesk.android.ui.DeskLanguage
import app.ytmdesk.android.ui.DeskStrings

@UnstableApi
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaLibrarySession? = null
    private var remoteSession: MediaSession? = null
    private var remoteSessionActive = false
    private var reverbFx: PresetReverb? = null
    private var outgoingPlayer: ExoPlayer? = null
    override fun onCreate() {
        super.onCreate()
        val desk = application as DeskApplication
        val gateway = desk.gateway
        val streams = object : LinkedHashMap<String, Pair<Long, ExtractedStream>>(16, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ExtractedStream>>) = size > 12
        }
        val audioHttp = OkHttpClient.Builder()
            .proxySelector(app.ytmdesk.android.core.ProxyConfig.selector)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .filterMusicAds(desk.adFilter)
            .build()
        val liveHlsUrls = ConcurrentHashMap<String, String>()
        val httpFactory = OkHttpDataSource.Factory(audioHttp)
        val fileUpstream = DefaultDataSource.Factory(this, httpFactory)
        val cachedUpstream = CacheDataSource.Factory()
            .setCache(desk.playerCache)
            .setUpstreamDataSourceFactory(StreamChunkDataSource.Factory(httpFactory))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val source = androidx.media3.datasource.DataSource.Factory {
            TrackAudioSource(
                fileSource = fileUpstream.createDataSource(),
                cacheSource = cachedUpstream.createDataSource(),
                playerCache = desk.playerCache,
                offline = { id ->
                    desk.offline.audio(id)?.also { synchronized(streams) { streams.remove(id) } }
                },
                localUri = { id -> desk.localMusic.uriFor(id) },
                resolve = { id, fresh ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    val cached = synchronized(streams) {
                        if (fresh) streams.remove(id)
                        streams[id]?.takeIf { now - it.first < 45_000 }?.second
                    }
                    cached ?: try {
                        val started = System.nanoTime()
                        val adaptiveQuality = app.ytmdesk.android.core.NetworkQualityTracker.selectAdaptiveStreamQuality(
                            com.metrolist.innertubex.extraction.AudioQuality.AUTO,
                            desk.networkQuality.value,
                        )
                        runBlocking {
                            withTimeout(25_000) {
                                gateway.stream(id, allowBoundedRange = true, audioQuality = adaptiveQuality)
                            }
                        }.also { stream ->
                            val elapsedMs = (System.nanoTime() - started) / 1_000_000
                            desk.reportNetworkSuccess(elapsedMs)
                            synchronized(streams) { streams[id] = android.os.SystemClock.elapsedRealtime() to stream }
                            Diagnostics.record("playback.resolve.ok", operation = if (stream.requireBoundedRange) "bounded_range" else "direct",
                                elapsedMs = elapsedMs)
                        }
                    } catch (e: Exception) {
                        if (!desk.isOfflineNow()) desk.reportNetworkFailure()
                        Diagnostics.record(if (e is TimeoutCancellationException) "playback.resolve.timeout" else "playback.resolve.failed",
                            e, includeNetwork = true)
                        throw StreamResolutionException(e)
                    }
                },
                resolved = { desk.resolvedAudio.value = it },
                onLiveDetected = { id, hlsUrl -> liveHlsUrls[id] = hlsUrl },
                isOffline = { desk.isOfflineNow() },
            )
        }
        val loadPolicy = object : DefaultLoadErrorHandlingPolicy(3) {
            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val error = info.exception
                val causes = generateSequence<Throwable>(error) { it.cause }
                if (causes.any { it is MusicAdBlocked || it is LiveStreamDetectedException } ||
                    error is HttpDataSource.InvalidResponseCodeException && error.responseCode in setOf(401, 403, 404, 410))
                    return C.TIME_UNSET
                if (causes.any { it is StreamResolutionException }) {
                    val temporary = app.ytmdesk.android.core.NetworkQualityTracker.isTransientNetworkError(error)
                    return if (temporary && info.errorCount <= 2) 650L * info.errorCount else C.TIME_UNSET
                }
                if (app.ytmdesk.android.core.NetworkQualityTracker.isTransientNetworkError(error) && info.errorCount <= 2) {
                    return 650L * info.errorCount
                }
                return super.getRetryDelayMsFor(info)
            }
        }
        val progressiveFactory = ProgressiveMediaSource.Factory(source).setLoadErrorHandlingPolicy(loadPolicy)
        val hlsFactory = HlsMediaSource.Factory(httpFactory).setLoadErrorHandlingPolicy(loadPolicy)
        val mediaSourceFactory = object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
                progressiveFactory.setDrmSessionManagerProvider(drmSessionManagerProvider)
                hlsFactory.setDrmSessionManagerProvider(drmSessionManagerProvider)
                return this
            }

            override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
                progressiveFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                hlsFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                return this
            }

            override fun getSupportedTypes(): IntArray = progressiveFactory.supportedTypes

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val uri = mediaItem.localConfiguration?.uri
                if (uri != null && uri.scheme in setOf("http", "https")) {
                    return ProgressiveMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
                }
                val hlsUrl = liveHlsUrls[mediaItem.mediaId]
                return if (!hlsUrl.isNullOrBlank()) {
                    hlsFactory.createMediaSource(
                        mediaItem.buildUpon()
                            .setUri(Uri.parse(hlsUrl))
                            .setMimeType(MimeTypes.APPLICATION_M3U8)
                            .build(),
                    )
                } else {
                    progressiveFactory.createMediaSource(mediaItem)
                }
            }
        }
        val haptics = desk.musicHaptics
        fun hapticsRequested() = desk.preferences.state.value.musicHaptics && haptics.supported
        fun useBeatEngine() = desk.preferences.state.value.musicHaptics && haptics.useBeatEngine
        fun useLiveHaptics() = useBeatEngine() && !haptics.offlineTimelineActive.value
        val beatGeneration = AtomicInteger()
        fun queueBeat(positionUs: Long, pulse: BeatPulse, currentStream: () -> Boolean) {
            val generation = beatGeneration.get()
            scope.launch {
                val playingPlayer = session?.player ?: return@launch
                val positionMs = positionUs / 1000
                while (playingPlayer.isPlaying && playingPlayer.volume > 0f && useLiveHaptics() &&
                    generation == beatGeneration.get() && currentStream()) {
                    val remaining = positionMs - playingPlayer.currentPosition
                    if (remaining < -85 || remaining > 6_000) return@launch
                    if (remaining <= 8) {
                        haptics.pulse(pulse, desk.preferences.state.value.hapticStrength)
                        return@launch
                    }
                    delay(((remaining - 8) / playingPlayer.playbackParameters.speed).toLong().coerceAtLeast(5))
                }
            }
        }
        val silenceProcessor = SilenceSkippingAudioProcessor()
        val dspProcessor = DeskDspAudioProcessor { desk.preferences.state.value }
        val processor = EqualizerProcessor { desk.equalizer.state.value }
        val spectrumProcessor = SpectrumTapProcessor({ desk.spectrumListeners.get() > 0 }) { bands ->
            desk.spectrumBands.value = bands
        }
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                BeatAudioSink(
                    DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(silenceProcessor, dspProcessor, processor, spectrumProcessor))
                        .build(),
                    ::useLiveHaptics,
                    ::queueBeat,
                )
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 50_000, 1_500, 3_500)
            .setTargetBufferBytes(6 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build().apply {
                volume = desk.preferences.state.value.phoneVolume
                setHandleAudioBecomingNoisy(true)
            }
        val timeline = HapticTimelinePlayer(player, scope, onModeChanged = { active ->
            beatGeneration.incrementAndGet()
            haptics.stop()
            haptics.offlineTimelineActive.value = active
        }, emit = { pulse ->
            if (useBeatEngine() && desk.preferences.state.value.offlineHapticTimeline) {
                haptics.pulse(pulse, desk.preferences.state.value.hapticStrength)
            }
        })
        fun refreshTimeline() {
            val item = player.currentMediaItem
            val localUri = item?.localConfiguration?.uri
            val file = if (useBeatEngine() && desk.preferences.state.value.offlineHapticTimeline && player.playWhenReady &&
                localUri?.scheme == "ytmdesk" && localUri.host in setOf("offline", "restore")) {
                desk.offline.audio(item.mediaId)
            } else null
            timeline.select(file)
        }
        fun applyAudioAttributes() {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setHapticChannelsMuted(!hapticsRequested() || haptics.useBeatEngine)
                    .build(),
                true,
            )
        }
        fun updateHaptics(audioSessionId: Int = player.audioSessionId) {
            haptics.update(player.isPlaying && hapticsRequested(), audioSessionId)
        }
        var reverbSessionId = C.AUDIO_SESSION_ID_UNSET
        fun applyReverb(audioSessionId: Int, presetName: String) {
            runCatching {
                if (presetName == "off" || audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) {
                    reverbFx?.enabled = false
                    return
                }
                if (reverbFx != null && reverbSessionId != audioSessionId) {
                    runCatching { reverbFx?.release() }
                    reverbFx = null
                }
                val preset = when (presetName) {
                    "hall" -> PresetReverb.PRESET_LARGEHALL
                    "room" -> PresetReverb.PRESET_MEDIUMROOM
                    else -> PresetReverb.PRESET_NONE
                }
                val fx = reverbFx ?: PresetReverb(0, audioSessionId).also {
                    reverbFx = it
                    reverbSessionId = audioSessionId
                }
                fx.preset = preset
                fx.enabled = preset != PresetReverb.PRESET_NONE
            }.onFailure {
                runCatching { reverbFx?.release() }
                reverbFx = null
                reverbSessionId = C.AUDIO_SESSION_ID_UNSET
            }
        }
        fun applyAudioEffects() {
            val opts = desk.preferences.state.value
            silenceProcessor.setEnabled(opts.skipSilence)
            val speed = opts.playbackSpeed.coerceIn(0.25f, 2.0f)
            val pitch = 2.0.pow(opts.playbackPitch.toDouble() / 12.0).toFloat().coerceIn(0.5f, 2.0f)
            if (player.playbackParameters.speed != speed || player.playbackParameters.pitch != pitch) {
                player.playbackParameters = PlaybackParameters(speed, pitch)
            }
            applyReverb(player.audioSessionId, opts.reverbPreset)
        }
        scope.launch {
            desk.preferences.state.map { listOf(it.playbackSpeed, it.playbackPitch, it.reverbPreset, it.skipSilence) }
                .distinctUntilChanged().collect { applyAudioEffects() }
        }
        var activeCrossfadeJob: Job? = null
        var crossfadedFromMediaId: String? = null
        fun stopOutgoingCrossfade() {
            activeCrossfadeJob?.cancel()
            activeCrossfadeJob = null
            runCatching {
                outgoingPlayer?.stop()
                outgoingPlayer?.release()
            }
            outgoingPlayer = null
            player.volume = desk.preferences.state.value.phoneVolume
        }
        val playing = MutableStateFlow(player.isPlaying)
        // Sleep timer + Fade-out + Dual-deck Crossfade monitor loop (event-driven: 0 wakeups when idle)
        scope.launch {
            var lastTrackIdForSleep: String? = null
            combine(
                playing,
                desk.preferences.state.map { it.crossfadeSeconds }.distinctUntilChanged(),
                desk.scheduledPlayback.sleepTimer,
            ) { isPlaying, fadeSecs, sleepState ->
                Triple(isPlaying, fadeSecs, sleepState)
            }.distinctUntilChanged().collectLatest { (isPlaying, fadeSecs, sleepState) ->
                val needsMonitor = sleepState.endOfTrack ||
                    desk.scheduledPlayback.remainingSleepMs() != null ||
                    (isPlaying && fadeSecs > 0) ||
                    activeCrossfadeJob != null
                if (!needsMonitor) {
                    val baseVol = desk.preferences.state.value.phoneVolume
                    if (activeCrossfadeJob == null && kotlin.math.abs(player.volume - baseVol) > 0.01f) {
                        player.volume = baseVol
                    }
                    lastTrackIdForSleep = null
                    return@collectLatest
                }
                while (isActive) {
                    val opts = desk.preferences.state.value
                    val baseVol = opts.phoneVolume
                    val curSleep = desk.scheduledPlayback.sleepTimer.value
                    val curId = player.currentMediaItem?.mediaId
                    if (curSleep.endOfTrack && lastTrackIdForSleep != null && curId != null && curId != lastTrackIdForSleep) {
                        player.pause()
                        desk.scheduledPlayback.cancelSleepTimer()
                        lastTrackIdForSleep = null
                    } else if (curSleep.endOfTrack && curId != null && player.isPlaying) {
                        lastTrackIdForSleep = curId
                    } else if (!curSleep.endOfTrack) {
                        lastTrackIdForSleep = null
                    }

                    val remSleep = desk.scheduledPlayback.remainingSleepMs()
                    if (remSleep != null) {
                        if (remSleep <= 0L) {
                            stopOutgoingCrossfade()
                            player.pause()
                            desk.scheduledPlayback.cancelSleepTimer()
                            player.volume = baseVol
                        } else if (opts.sleepFadeOut && remSleep <= 10_000L && activeCrossfadeJob == null && player.isPlaying) {
                            player.volume = baseVol * (remSleep / 10_000f).coerceIn(0.05f, 1f)
                        }
                    } else if (activeCrossfadeJob == null && kotlin.math.abs(player.volume - baseVol) > 0.01f) {
                        player.volume = baseVol
                    }

                    val curFade = opts.crossfadeSeconds
                    val curItem = player.currentMediaItem
                    val dur = player.duration
                    val pos = player.currentPosition
                    if (curFade > 0 && activeCrossfadeJob == null && player.isPlaying &&
                        curItem != null && curItem.mediaId != crossfadedFromMediaId &&
                        dur != C.TIME_UNSET && dur > (curFade + 3) * 1000L && pos > 2000L &&
                        player.repeatMode != Player.REPEAT_MODE_ONE && player.hasNextMediaItem()
                    ) {
                        val nextIdx = player.nextMediaItemIndex
                        val nextItem = if (nextIdx != C.INDEX_UNSET) player.getMediaItemAt(nextIdx) else null
                        val sameArtist = opts.crossfadeSkipSameAlbum && nextItem != null &&
                            !curItem.mediaMetadata.artist.isNullOrBlank() &&
                            curItem.mediaMetadata.artist == nextItem.mediaMetadata.artist &&
                            !curItem.mediaMetadata.albumTitle.isNullOrBlank() &&
                            curItem.mediaMetadata.albumTitle == nextItem.mediaMetadata.albumTitle
                        if (!sameArtist && (dur - pos) <= curFade * 1000L) {
                            crossfadedFromMediaId = curItem.mediaId
                            activeCrossfadeJob = scope.launch {
                                val fadeRenderers = DefaultRenderersFactory(this@PlaybackService)
                                val aux = ExoPlayer.Builder(this@PlaybackService, fadeRenderers)
                                    .setLoadControl(loadControl)
                                    .setMediaSourceFactory(mediaSourceFactory)
                                    .build()
                                outgoingPlayer = aux
                                try {
                                    aux.volume = player.volume
                                    aux.playbackParameters = player.playbackParameters
                                    aux.setMediaItem(curItem, pos)
                                    aux.prepare()
                                    aux.playWhenReady = true
                                    var waitMs = 0
                                    while (aux.playbackState != Player.STATE_READY && waitMs < 500) {
                                        delay(25)
                                        waitMs += 25
                                    }
                                    if (aux.playbackState == Player.STATE_READY) {
                                        player.volume = 0f
                                        player.seekToNextMediaItem()
                                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                                        player.play()
                                        var bufWait = 0
                                        while (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady && bufWait < 2000) {
                                            delay(40)
                                            bufWait += 40
                                        }
                                        val steps = (curFade * 20).coerceAtLeast(10)
                                        val stepMs = (curFade * 1000L) / steps
                                        for (step in 1..steps) {
                                            if (!player.playWhenReady) break
                                            val frac = step.toFloat() / steps
                                            val targetVol = desk.preferences.state.value.phoneVolume
                                            aux.volume = targetVol * (1f - frac)
                                            player.volume = targetVol * frac
                                            delay(stepMs)
                                        }
                                    }
                                } finally {
                                    runCatching {
                                        aux.stop()
                                        aux.release()
                                    }
                                    if (outgoingPlayer === aux) outgoingPlayer = null
                                    player.volume = desk.preferences.state.value.phoneVolume
                                    crossfadedFromMediaId = null
                                    activeCrossfadeJob = null
                                }
                            }
                        }
                    }
                    val fastPoll = activeCrossfadeJob != null ||
                        (remSleep != null && remSleep <= 12_000L) ||
                        (curFade > 0 && dur != C.TIME_UNSET && (dur - pos) <= (curFade + 4) * 1000L)
                    delay(if (fastPoll) 150L else 1000L)
                }
            }
        }
        applyAudioEffects()
        applyAudioAttributes()
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
                updateHaptics(audioSessionId)
                applyAudioEffects()
            }

            override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                updateHaptics()
            }

            override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                if (eventTime.mediaPeriodId?.windowSequenceNumber != eventTime.currentMediaPeriodId?.windowSequenceNumber)
                    return
                val trackId = player.currentMediaItem?.mediaId ?: return
                val stream = synchronized(streams) { streams[trackId]?.second }
                desk.quality.value = AudioQuality(
                    trackId = trackId,
                    codec = format.codecs ?: stream?.codecs ?: format.sampleMimeType ?: stream?.mimeType,
                    bitrate = format.bitrate.takeIf { it > 0 } ?: stream?.bitrate ?: 0,
                    sampleRate = format.sampleRate.takeIf { it > 0 } ?: stream?.sampleRate ?: 0,
                    channels = format.channelCount,
                    container = (stream?.mimeType ?: format.containerMimeType)?.substringBefore(';')?.trim(),
                    averageBitrate = format.averageBitrate.takeIf { it > 0 } ?: 0,
                    itag = stream?.itag ?: 0,
                    contentLength = stream?.contentLengthBytes ?: 0L,
                )
            }
        })
        val queueStore = PlaybackQueueStore(this)
        restoreQueue(player, queueStore, scope)
        var radioJob: Job? = null
        var radioRequest: Pair<String, String>? = null
        var radioAttemptSeed: String? = null
        var radioAttemptCount = 0
        var lastErrorTrackId: String? = null
        var sameTrackRetryCount = 0
        var consecutiveSkipCount = 0
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val item = player.currentMediaItem ?: return
                val isEnded = player.playbackState == Player.STATE_ENDED
                if (item.mediaId.startsWith("local:") || !desk.preferences.state.value.autoplaySimilar ||
                    !player.playWhenReady || player.repeatMode == Player.REPEAT_MODE_ONE) return
                if (desk.isOfflineNow() || (desk.isWeakNetworkNow() && !isEnded)) return
                // Support both radio-tagged queues AND regular playlists/albums when near the end of the queue!
                val remaining = player.mediaItemCount - 1 - player.currentMediaItemIndex
                val threshold = if (item.radio != null) 3 else 1
                if (remaining > threshold && !isEnded) return
                if (radioJob?.isActive == true) return
                val effectiveRadio = item.radio ?: "auto:${item.mediaId}"
                if (radioRequest != null && radioRequest?.second != item.mediaId) {
                    radioRequest = null
                }
                val seed = effectiveRadio to item.mediaId
                // Allow retry on STATE_ENDED even if an earlier prefetch failed, up to 3 attempts per track
                if (radioRequest == seed && !isEnded) return
                if (radioAttemptSeed != item.mediaId) {
                    radioAttemptSeed = item.mediaId
                    radioAttemptCount = 0
                }
                if (radioAttemptCount >= 3) return
                radioAttemptCount++
                radioRequest = seed
                val requestedMediaId = item.mediaId
                radioJob = scope.launch {
                    try {
                        val recommendations = withTimeoutOrNull(12_000) { gateway.radio(requestedMediaId) }.orEmpty()
                        if (player.currentMediaItem?.mediaId != requestedMediaId) return@launch
                        val oldSize = player.mediaItemCount
                        val existing = (0 until oldSize).map { player.getMediaItemAt(it).mediaId }.toSet()
                        val existingKeys = (0 until oldSize).mapNotNull { idx ->
                            val meta = player.getMediaItemAt(idx).mediaMetadata
                            val t = meta.title?.toString().orEmpty()
                            val a = meta.artist?.toString().orEmpty()
                            radioSongKey(t, a).takeIf { it.isNotEmpty() }
                        }.toSet()
                        val next = newRadioTracks(recommendations, existing, existingKeys)
                        if (next.isEmpty()) {
                            // Do not permanently poison radioRequest on empty/failed fetch
                            radioRequest = null
                            return@launch
                        }
                        val waiting = player.playbackState == Player.STATE_ENDED && player.playWhenReady
                        player.addMediaItems(next.map { it.mediaItem("ytmdesk://restore/${it.id}", effectiveRadio) })
                        if (waiting) {
                            player.seekToDefaultPosition(oldSize)
                            player.prepare()
                            player.play()
                        }
                        Diagnostics.record("playback.radio.ready", count = next.size)
                    } catch (error: CancellationException) {
                        radioRequest = null
                        throw error
                    } catch (error: Exception) {
                        radioRequest = null
                        Diagnostics.record("playback.radio.failed", error)
                    }
                }
            }
        })
        fun syncFloatingClock() {
            val cur = player.currentMediaItem ?: return
            val fs = desk.floatingState.value
            if (fs.trackId == cur.mediaId) {
                desk.floatingState.value = fs.copy(
                    playing = player.isPlaying,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L),
                    sampledAtMs = android.os.SystemClock.elapsedRealtime(),
                    playbackRate = player.playbackParameters.speed.toDouble(),
                )
            }
        }
        val playbackTransition = MutableStateFlow(0L)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing.value = isPlaying
                if (isPlaying) {
                    lastErrorTrackId = null
                    sameTrackRetryCount = 0
                    consecutiveSkipCount = 0
                } else {
                    beatGeneration.incrementAndGet()
                    desk.listening.pause()
                    desk.spectrumBands.value = FloatArray(SpectrumTapProcessor.BAND_COUNT)
                }
                updateHaptics()
                timeline.reschedule()
                syncFloatingClock()
                val cur = player.currentMediaItem
                val curTitle = cur?.let {
                    app.ytmdesk.android.catalog.OriginalTitleResolver.applyCachedTitle(
                        this@PlaybackService, it.mediaId, it.mediaMetadata.title?.toString().orEmpty(), it.mediaMetadata.artist?.toString().orEmpty(),
                    )
                }.orEmpty()
                app.ytmdesk.android.widget.DeskMediaWidgetProvider.updateAll(
                    this@PlaybackService,
                    curTitle,
                    cur?.mediaMetadata?.artist?.toString().orEmpty(),
                    cur?.mediaMetadata?.artworkUri?.toString().orEmpty(),
                    isPlaying,
                    trackId = cur?.mediaId.orEmpty(),
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L),
                )
            }

            private var hadReadyForCurrentTrack = false

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    hadReadyForCurrentTrack = true
                    syncFloatingClock()
                } else if (playbackState == Player.STATE_BUFFERING) {
                    if (hadReadyForCurrentTrack && player.playWhenReady && player.currentPosition > 0L && !desk.isOfflineNow()) {
                        desk.reportPlaybackRebuffer()
                    }
                    syncFloatingClock()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refreshTimeline()

            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                timeline.reschedule()
                syncFloatingClock()
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                beatGeneration.incrementAndGet()
                if (useBeatEngine()) haptics.stop()
                refreshTimeline()
                timeline.reschedule()
                desk.listening.pause()
                syncFloatingClock()
                val cur = player.currentMediaItem
                if (cur != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.coerceAtLeast(0L)
                    val fs = desk.floatingState.value
                    val lyric = if (fs.trackId == cur.mediaId && fs.lyrics != null && fs.lyrics.synced && fs.lyrics.lines.isNotEmpty()) {
                        fs.lyrics.lines.lastOrNull { it.start <= pos + fs.offsetMs }?.text?.trim().orEmpty()
                    } else ""
                    val dispTitle = app.ytmdesk.android.catalog.OriginalTitleResolver.applyCachedTitle(
                        this@PlaybackService, cur.mediaId, cur.mediaMetadata.title?.toString().orEmpty(), cur.mediaMetadata.artist?.toString().orEmpty(),
                    )
                    app.ytmdesk.android.widget.DeskMediaWidgetProvider.updateProgressAndLyric(
                        this@PlaybackService,
                        trackId = cur.mediaId,
                        title = dispTitle,
                        artist = cur.mediaMetadata.artist?.toString().orEmpty(),
                        artworkUrl = cur.mediaMetadata.artworkUri?.toString().orEmpty(),
                        playing = player.isPlaying,
                        positionMs = pos,
                        durationMs = dur,
                        lyricLine = lyric,
                    )
                }
            }

            private var offlineSkipping = false

            private fun skipToOfflinePlayable(direction: Int): Boolean {
                if (offlineSkipping) return false
                val count = player.mediaItemCount
                if (count <= 0) return false
                val ids = (0 until count).map { player.getMediaItemAt(it).mediaId }
                val nextIdx = OfflineQueueNavigator.findNextPlayableIndex(
                    trackIds = ids,
                    currentIndex = player.currentMediaItemIndex,
                    direction = direction,
                    repeatMode = player.repeatMode,
                ) { id -> desk.isTrackPlayableOffline(id) }
                if (nextIdx != null) {
                    offlineSkipping = true
                    try {
                        player.seekToDefaultPosition(nextIdx)
                        player.prepare()
                        player.play()
                    } finally {
                        offlineSkipping = false
                    }
                    return true
                }
                player.pause()
                desk.offlineToast.tryEmit("离线队列中没有可播放的已下载歌曲")
                return false
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                hadReadyForCurrentTrack = false
                playbackTransition.value++
                refreshTimeline()
                if (mediaItem != null && desk.isOfflineNow() && player.playWhenReady &&
                    !desk.isTrackPlayableOffline(mediaItem.mediaId) && !offlineSkipping
                ) {
                    if (skipToOfflinePlayable(direction = 1)) return
                }
                if (desk.quality.value?.trackId != mediaItem?.mediaId) desk.quality.value = null
                val nextId = mediaItem?.mediaId
                val nextArtist = mediaItem?.mediaMetadata?.artist?.toString().orEmpty()
                val nextArtwork = desk.resolveCoverUri(
                    nextId.orEmpty(),
                    mediaItem?.mediaMetadata?.artworkUri?.toString().orEmpty(),
                )
                val nextTitle = if (nextId != null) {
                    app.ytmdesk.android.catalog.OriginalTitleResolver.applyCachedTitle(
                        this@PlaybackService, nextId, mediaItem.mediaMetadata.title?.toString().orEmpty(), nextArtist,
                    )
                } else ""
                val curFloat = desk.floatingState.value
                if (curFloat.trackId != nextId) {
                    desk.floatingState.value = curFloat.copy(
                        trackId = nextId,
                        title = nextTitle,
                        artist = nextArtist,
                        artwork = nextArtwork,
                        playing = player.isPlaying,
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = player.duration.coerceAtLeast(0L),
                        sampledAtMs = android.os.SystemClock.elapsedRealtime(),
                        playbackRate = player.playbackParameters.speed.toDouble(),
                        lyrics = null,
                        translations = emptyMap(),
                        romanizations = emptyMap(),
                    )
                }
                desk.listening.newPlay()
                app.ytmdesk.android.widget.DeskMediaWidgetProvider.updateAll(
                    this@PlaybackService,
                    nextTitle,
                    nextArtist,
                    nextArtwork,
                    player.isPlaying,
                    trackId = mediaItem?.mediaId.orEmpty(),
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L),
                    lyricLine = "",
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                val live = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<LiveStreamDetectedException>()
                    .firstOrNull()
                val idx = player.currentMediaItemIndex
                val cur = player.currentMediaItem ?: return
                if (live != null && idx != C.INDEX_UNSET && cur.mediaId == live.videoId) {
                    liveHlsUrls[live.videoId] = live.hlsUrl
                    player.replaceMediaItem(idx, cur)
                    player.prepare()
                    player.play()
                    return
                }
                if (idx == C.INDEX_UNSET || !player.playWhenReady) return
                if (desk.isOfflineNow()) {
                    Diagnostics.record("playback.error.offline_skip", operation = cur.mediaId)
                    skipToOfflinePlayable(direction = 1)
                    return
                }
                if (app.ytmdesk.android.core.NetworkQualityTracker.isTransientNetworkError(error)) {
                    desk.reportNetworkFailure()
                }
                // Auto-recover from expired 403 stream URLs or transient track errors with bounded backoff retries
                if (lastErrorTrackId != cur.mediaId) {
                    lastErrorTrackId = cur.mediaId
                    sameTrackRetryCount = 0
                }
                if (!cur.mediaId.startsWith("local:") && sameTrackRetryCount < 2) {
                    sameTrackRetryCount++
                    val attempt = sameTrackRetryCount
                    val retryId = cur.mediaId
                    Diagnostics.record("playback.error.retry_resolve", operation = "$retryId#$attempt")
                    scope.launch {
                        delay(650L * attempt)
                        if (player.currentMediaItem?.mediaId != retryId || !player.playWhenReady) return@launch
                        val currentIdx = player.currentMediaItemIndex
                        if (currentIdx == C.INDEX_UNSET) return@launch
                        val refreshed = cur.buildUpon().setUri("ytmdesk://restore/$retryId").build()
                        player.replaceMediaItem(currentIdx, refreshed)
                        player.prepare()
                        player.play()
                    }
                } else if (consecutiveSkipCount < 3 && player.hasNextMediaItem()) {
                    consecutiveSkipCount++
                    sameTrackRetryCount = 0
                    Diagnostics.record("playback.error.skip_next", operation = cur.mediaId)
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })
        scope.launch {
            var reportedTransition: Long? = null
            var countedTransition: Long? = null
            combine(playing, playbackTransition, desk.preferences.state.map { it.syncAccountHistory }.distinctUntilChanged()) {
                isPlaying, transition, sync -> transition.takeIf { isPlaying } to sync
            }.collectLatest { (transition, sync) ->
                if (transition == null) return@collectLatest
                val needsRegistration = sync && transition != reportedTransition && gateway.signedIn
                if (transition == countedTransition && !needsRegistration) return@collectLatest
                val item = player.currentMediaItem ?: return@collectLatest
                if (transition != countedTransition) {
                    delay(15_000)
                    countedTransition = transition
                    try {
                        desk.localRecap.record(app.ytmdesk.android.catalog.Track(item.mediaId,
                            item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty()))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Diagnostics.record("catalog.recap.local_failed", error)
                    }
                }
                if (!needsRegistration || item.mediaId.startsWith("local:")) return@collectLatest
                try {
                    val reported = gateway.registerPlayback(item.mediaId) {
                        desk.preferences.state.value.syncAccountHistory && player.isPlaying &&
                            playbackTransition.value == transition && player.currentMediaItem?.mediaId == item.mediaId
                    }
                    if (reported) reportedTransition = transition
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Diagnostics.record("catalog.history.sync_failed", error)
                }
            }
        }
        val sponsor = MusicSegments()
        scope.launch {
            combine(desk.preferences.state.map { it.musicHaptics to it.offlineHapticTimeline }.distinctUntilChanged(),
                haptics.vendorUnavailable) { preferences, vendorUnavailable -> preferences to vendorUnavailable }.collect {
                beatGeneration.incrementAndGet()
                applyAudioAttributes()
                updateHaptics()
                refreshTimeline()
            }
        }
        scope.launch {
            desk.preferences.state.map { it.discordRelay }.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) desk.presence.stop()
            }
        }
        scope.launch {
            combine(playing, desk.preferences.state, desk.listening.status) { isPlaying, options, history ->
                Triple(isPlaying && options.sponsorBlock, isPlaying && history.connected.isNotEmpty(),
                    options.discordRelay || history.pending > 0)
            }.distinctUntilChanged().collectLatest { (skip, record, background) ->
                if (!skip) sponsor.cancelLookup()
                if (!skip && !record && !background) return@collectLatest
                while (isActive) {
                    val item = player.currentMediaItem
                    if (item != null && player.isPlaying) {
                        if (skip) sponsor.update(scope, player, item.mediaId)
                        if (record) desk.listening.update(scope, player, item)
                    }
                    desk.listening.flush(scope)
                    if (desk.preferences.state.value.discordRelay) desk.presence.update(scope, player)
                    delay(if (player.isPlaying && (skip || record)) 500 else 1200)
                }
            }
        }
        scope.launch {
            playing.collectLatest { isPlaying ->
                if (!isPlaying) return@collectLatest
                val mgr = android.appwidget.AppWidgetManager.getInstance(this@PlaybackService)
                val comp = android.content.ComponentName(
                    this@PlaybackService,
                    app.ytmdesk.android.widget.DeskMediaWidgetProvider::class.java,
                )
                val pm = getSystemService(android.os.PowerManager::class.java)
                while (isActive) {
                    val hasWidgets = mgr.getAppWidgetIds(comp).isNotEmpty()
                    val screenOn = pm?.isInteractive != false
                    val cur = player.currentMediaItem
                    if (hasWidgets && screenOn && cur != null && player.isPlaying) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.coerceAtLeast(0L)
                        val fs = desk.floatingState.value
                        val lyric = if (fs.trackId == cur.mediaId && fs.lyrics != null && fs.lyrics.synced && fs.lyrics.lines.isNotEmpty()) {
                            fs.lyrics.lines.lastOrNull { it.start <= pos + fs.offsetMs }?.text?.trim().orEmpty()
                        } else ""
                        app.ytmdesk.android.widget.DeskMediaWidgetProvider.updateProgressAndLyric(
                            this@PlaybackService,
                            trackId = cur.mediaId,
                            title = cur.mediaMetadata.title?.toString().orEmpty(),
                            artist = cur.mediaMetadata.artist?.toString().orEmpty(),
                            artworkUrl = cur.mediaMetadata.artworkUri?.toString().orEmpty(),
                            playing = true,
                            positionMs = pos,
                            durationMs = dur,
                            lyricLine = lyric,
                        )
                    }
                    delay(if (hasWidgets && screenOn) 1_000L else 3_000L)
                }
            }
        }
        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val baseNotificationProvider = DefaultMediaNotificationProvider.Builder(this).build()
        setMediaNotificationProvider(object : androidx.media3.session.MediaNotification.Provider {
            override fun createNotification(
                mediaSession: MediaSession,
                customLayout: com.google.common.collect.ImmutableList<CommandButton>,
                actionFactory: androidx.media3.session.MediaNotification.ActionFactory,
                onNotificationChangedCallback: androidx.media3.session.MediaNotification.Provider.Callback,
            ): androidx.media3.session.MediaNotification {
                val built = baseNotificationProvider.createNotification(
                    mediaSession, customLayout, actionFactory, onNotificationChangedCallback,
                )
                val notif = built.notification
                val meta = mediaSession.player.mediaMetadata
                val title = meta.title?.toString().orEmpty()
                val artist = meta.artist?.toString().orEmpty()
                val tickerText = if (artist.isNotBlank()) "$title - $artist" else title
                notif.extras.apply {
                    // Cross-brand Dynamic Island / Live Alerts / Fluid Cloud / Atomic Island / Magic Capsule / Now Bar hints
                    putBoolean("android.requestPromotedOngoing", true)
                    putBoolean("miui.focus.enable", true)
                    if (tickerText.isNotBlank()) putString("miui.focus.ticker", tickerText)
                    putBoolean("oplus.live_window.enable", true)
                    putBoolean("android.media.extra.CAPSULE_ENABLE", true)
                    putBoolean("vivo.island.media", true)
                    putBoolean("originos.island.enable", true)
                    putBoolean("honor.capsule.enable", true)
                    putBoolean("ticker_icon_switch", true)
                }
                return built
            }

            override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
                baseNotificationProvider.handleCustomCommand(session, action, extras)

            override fun getNotificationChannelInfo() = baseNotificationProvider.notificationChannelInfo
        })

        fun ensureOverlayPermOrOpen(): Boolean {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { startActivity(intent) }
                return false
            }
            return true
        }
        fun toggleOverlayLyricsFromMedia() {
            if (!ensureOverlayPermOrOpen()) return
            desk.preferences.update { it.copy(overlayEnabled = !it.overlayEnabled) }
            FloatingOverlayService.sync(desk, desk.preferences.state.value)
        }
        fun toggleNowWidgetFromMedia() {
            if (!ensureOverlayPermOrOpen()) return
            desk.preferences.update { it.copy(nowWidgetEnabled = !it.nowWidgetEnabled) }
            FloatingOverlayService.sync(desk, desk.preferences.state.value)
        }
        fun overlayButton(enabled: Boolean): CommandButton {
            val s = DeskStrings.load(this, DeskLanguage.load(this))
            return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_OVERLAY_LYRICS, Bundle.EMPTY))
                .setCustomIconResId(if (enabled) R.drawable.ic_lyrics_on else R.drawable.ic_lyrics_off)
                .setDisplayName(s(if (enabled) "关闭悬浮歌词" else "开启悬浮歌词"))
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                .build()
        }
        fun nowWidgetButton(enabled: Boolean): CommandButton {
            val s = DeskStrings.load(this, DeskLanguage.load(this))
            return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setSessionCommand(SessionCommand(ACTION_TOGGLE_NOW_WIDGET, Bundle.EMPTY))
                .setCustomIconResId(if (enabled) R.drawable.ic_widget_on else R.drawable.ic_widget_off)
                .setDisplayName(s(if (enabled) "关闭悬浮当前歌曲" else "开启悬浮当前歌曲"))
                .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
                .build()
        }
        fun islandButtons(opts: app.ytmdesk.android.DeskOptions = desk.preferences.state.value): List<CommandButton> =
            listOf(nowWidgetButton(opts.nowWidgetEnabled), overlayButton(opts.overlayEnabled))

        val initialButtons = islandButtons()
        session = MediaLibrarySession.Builder(this, player, object : CarLibraryCallback(desk, scope) {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                    .add(SessionCommand(ACTION_TOGGLE_OVERLAY_LYRICS, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_TOGGLE_NOW_WIDGET, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(commands)
                    .setMediaButtonPreferences(islandButtons())
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_TOGGLE_OVERLAY_LYRICS) {
                    toggleOverlayLyricsFromMedia()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                if (customCommand.customAction == ACTION_TOGGLE_NOW_WIDGET) {
                    toggleNowWidgetFromMedia()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }

            override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
                mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> =
                resolvePlaybackItems(mediaItems)

            override fun onPlaybackResumption(
                session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
                Diagnostics.record("playback.session.resume", operation = if (isForPlayback) "playback" else "metadata")
                val saved = queueStore.read()
                val current = session.player
                if (current.mediaItemCount > 0) {
                    MediaSession.MediaItemsWithStartPosition(
                        (0 until current.mediaItemCount).map(current::getMediaItemAt),
                        current.currentMediaItemIndex, current.currentPosition.coerceAtLeast(0),
                    )
                } else {
                    checkNotNull(saved) { "No previously played tracks" }
                    if (isForPlayback) {
                        current.shuffleModeEnabled = saved.shuffle
                        current.repeatMode = saved.repeat
                    }
                    MediaSession.MediaItemsWithStartPosition(saved.restoredItems(), saved.index, saved.position)
                }
            }
        }).setSessionActivity(sessionActivityIntent)
            .setMediaButtonPreferences(initialButtons)
            .build().also { built ->
                built.setCustomLayout(initialButtons)
            }

        val remotePlayer = RemoteDeskPlayer { cmd, pos ->
            desk.remoteCommandHandler?.invoke(cmd, pos)
        }
        fun ensureRemoteSession(): MediaSession {
            remoteSession?.let { return it }
            val btns = islandButtons()
            return MediaSession.Builder(this, remotePlayer)
                .setId("remote-pc")
                .setSessionActivity(sessionActivityIntent)
                .setMediaButtonPreferences(btns)
                .setCallback(object : MediaSession.Callback {
                    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                        val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                            .add(SessionCommand(ACTION_TOGGLE_OVERLAY_LYRICS, Bundle.EMPTY))
                            .add(SessionCommand(ACTION_TOGGLE_NOW_WIDGET, Bundle.EMPTY))
                            .build()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(commands)
                            .setMediaButtonPreferences(islandButtons())
                            .build()
                    }

                    override fun onCustomCommand(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        customCommand: SessionCommand,
                        args: Bundle,
                    ): ListenableFuture<SessionResult> {
                        if (customCommand.customAction == ACTION_TOGGLE_OVERLAY_LYRICS) {
                            toggleOverlayLyricsFromMedia()
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        if (customCommand.customAction == ACTION_TOGGLE_NOW_WIDGET) {
                            toggleNowWidgetFromMedia()
                            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        }
                        return super.onCustomCommand(session, controller, customCommand, args)
                    }
                })
                .build().also { built ->
                    built.setCustomLayout(btns)
                    remoteSession = built
                }
        }

        scope.launch {
            desk.preferences.state.map { it.overlayEnabled to it.nowWidgetEnabled }.distinctUntilChanged().collect { (ov, nw) ->
                val btns = listOf(nowWidgetButton(nw), overlayButton(ov))
                session?.setMediaButtonPreferences(btns)
                session?.setCustomLayout(btns)
                val activeRemote = remoteSession
                activeRemote?.setMediaButtonPreferences(btns)
                activeRemote?.setCustomLayout(btns)
                if (remoteSessionActive && activeRemote != null) {
                    super.onUpdateNotification(activeRemote, activeRemote.player.playWhenReady)
                } else {
                    session?.let { s -> if (s.player.currentMediaItem != null) super.onUpdateNotification(s, s.player.playWhenReady) }
                }
            }
        }
        scope.launch {
            desk.remotePlaybackState.collect { snap ->
                if (snap != null) {
                    if (player.isPlaying) player.pause()
                    remotePlayer.updateSnapshot(snap)
                    val activeRemote = ensureRemoteSession()
                    if (!remoteSessionActive) {
                        addSession(activeRemote)
                        remoteSessionActive = true
                    }
                    super.onUpdateNotification(activeRemote, snap.playing)
                } else {
                    remotePlayer.updateSnapshot(null)
                    if (remoteSessionActive) {
                        remoteSession?.let(::removeSession)
                        remoteSessionActive = false
                    }
                    remoteSession?.release()
                    remoteSession = null
                    session?.let { s -> if (s.player.currentMediaItem != null) super.onUpdateNotification(s, s.player.playWhenReady) }
                }
            }
        }
        Diagnostics.record("playback.session.ready")
    }
    private fun ensureWidgetForeground(title: String) {
        val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channel, "播放", NotificationManager.IMPORTANCE_LOW)
        )
        runCatching {
            startForeground(
                DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID,
                Notification.Builder(this, channel)
                    .setContentTitle(title.ifBlank { "YTM Desk Next" })
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .build(),
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WIDGET_PLAY_PAUSE, "app.ytmdesk.WIDGET_TOGGLE" -> {
                val p = session?.player
                val wasPlaying = p?.isPlaying == true
                if (!wasPlaying) ensureWidgetForeground(p?.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty())
                if (p != null) {
                    if (wasPlaying) {
                        p.pause()
                    } else {
                        if (p.currentMediaItem == null && p.mediaItemCount > 0) p.prepare()
                        p.play()
                    }
                    if (!p.playWhenReady) stopForeground(STOP_FOREGROUND_DETACH)
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                return START_NOT_STICKY
            }
            ACTION_WIDGET_NEXT -> {
                val p = session?.player
                val desk = application as DeskApplication
                if (p?.isPlaying != true) ensureWidgetForeground(p?.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty())
                if (p != null) {
                    if (desk.isOfflineNow()) {
                        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }
                        val nextIdx = OfflineQueueNavigator.findNextPlayableIndex(
                            ids, p.currentMediaItemIndex, 1, p.repeatMode,
                        ) { desk.isTrackPlayableOffline(it) }
                        if (nextIdx != null) {
                            p.seekToDefaultPosition(nextIdx)
                            p.prepare()
                            p.play()
                        } else {
                            desk.offlineToast.tryEmit("离线队列中没有可播放的已下载歌曲")
                            if (!p.isPlaying) stopForeground(STOP_FOREGROUND_DETACH)
                        }
                    } else if (p.hasNextMediaItem()) {
                        p.seekToNextMediaItem()
                        if (!p.isPlaying) p.play()
                    } else if (!p.isPlaying) {
                        stopForeground(STOP_FOREGROUND_DETACH)
                    }
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                return START_NOT_STICKY
            }
            ACTION_WIDGET_PREV -> {
                val p = session?.player
                val desk = application as DeskApplication
                if (p?.isPlaying != true) ensureWidgetForeground(p?.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty())
                if (p != null) {
                    if (desk.isOfflineNow()) {
                        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }
                        val prevIdx = OfflineQueueNavigator.findNextPlayableIndex(
                            ids, p.currentMediaItemIndex, -1, p.repeatMode,
                        ) { desk.isTrackPlayableOffline(it) }
                        if (prevIdx != null) {
                            p.seekToDefaultPosition(prevIdx)
                            p.prepare()
                            p.play()
                        } else {
                            desk.offlineToast.tryEmit("离线队列中没有可播放的已下载歌曲")
                            if (!p.isPlaying) stopForeground(STOP_FOREGROUND_DETACH)
                        }
                    } else {
                        p.seekToPreviousMediaItem()
                        if (!p.isPlaying) p.play()
                    }
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                }
                return START_NOT_STICKY
            }
        }
        if (intent?.action != ScheduledPlayback.START_ACTION) return super.onStartCommand(intent, flags, startId)
        val strings = DeskStrings.load(this, DeskLanguage.load(this))
        val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channel, strings("播放"), NotificationManager.IMPORTANCE_LOW))
        val current = session
        val alarm = (application as DeskApplication).scheduledPlayback.take(intent.getStringExtra(ScheduledPlayback.TOKEN))
        if (current == null || alarm == null) {
            startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID,
                Notification.Builder(this, channel).setContentTitle(strings("定时播放"))
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setVisibility(Notification.VISIBILITY_PUBLIC).build())
            stopForeground(STOP_FOREGROUND_REMOVE)
            return START_NOT_STICKY
        }
        startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID,
            Notification.Builder(this, channel).setContentTitle(alarm.track.title)
                .setContentText(strings("定时播放")).setSmallIcon(android.R.drawable.ic_media_play)
                .setVisibility(Notification.VISIBILITY_PUBLIC).build())
        addSession(current)
        current.player.run {
            if (currentMediaItem?.mediaId != alarm.track.id || !isPlaying) {
                setMediaItem(alarm.track.mediaItem("ytmdesk://restore/${alarm.track.id}", alarm.token))
                prepare()
                play()
            }
        }
        Diagnostics.record("playback.schedule.triggered")
        return START_NOT_STICKY
    }
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (remoteSessionActive && session.id != "remote-pc") return
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        val current = session ?: return null
        return current.takeIf { controllerInfo.packageName == packageName || controllerInfo.isTrusted ||
            current.isAutoCompanionController(controllerInfo) || current.isAutomotiveController(controllerInfo) }
    }
    override fun onDestroy() {
        scope.cancel()
        val desk = application as DeskApplication
        desk.musicHaptics.stop()
        desk.musicHaptics.offlineTimelineActive.value = false
        desk.quality.value = null
        runCatching { reverbFx?.release() }
        reverbFx = null
        runCatching {
            outgoingPlayer?.stop()
            outgoingPlayer?.release()
        }
        outgoingPlayer = null
        if (remoteSessionActive) {
            remoteSession?.let(::removeSession)
            remoteSessionActive = false
        }
        remoteSession?.release()
        remoteSession = null
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        internal const val ACTION_TOGGLE_OVERLAY_LYRICS = "app.ytmdesk.android.ACTION_TOGGLE_OVERLAY_LYRICS"
        internal const val ACTION_TOGGLE_NOW_WIDGET = "app.ytmdesk.android.ACTION_TOGGLE_NOW_WIDGET"
        internal const val ACTION_WIDGET_PLAY_PAUSE = "app.ytmdesk.android.ACTION_WIDGET_PLAY_PAUSE"
        internal const val ACTION_WIDGET_NEXT = "app.ytmdesk.android.ACTION_WIDGET_NEXT"
        internal const val ACTION_WIDGET_PREV = "app.ytmdesk.android.ACTION_WIDGET_PREV"
    }
}

private val videoVariantRegex = Regex(
    """(?i)(\s*[\(\[【（]?\s*(official\s*(music\s*)?(video|audio)|music\s*video|lyric\s*video|visualizer|mv|pv|live|audio|lyrics)\s*[\)\]】）]?)+$"""
)
private val nonAlnumCjkRegex = Regex("""[^a-z0-9\u4e00-\u9fff\u3040-\u30ff\uac00-\ud7af]+""")

internal fun isVideoVariantTitle(title: String): Boolean =
    videoVariantRegex.containsMatchIn(title.trim())

internal fun radioSongKey(title: String, artist: String): String {
    val cleanTitle = title.trim().replace(videoVariantRegex, "").lowercase()
    val normTitle = nonAlnumCjkRegex.replace(cleanTitle, "")
    if (normTitle.isEmpty()) return ""
    val primaryArtist = artist.split(Regex("""\s*[,•·&]\s*|\s+(?:feat\.?|ft\.?)\s+""", RegexOption.IGNORE_CASE))
        .firstOrNull().orEmpty().lowercase()
    val normArtist = nonAlnumCjkRegex.replace(primaryArtist, "")
    return "$normTitle|$normArtist"
}

internal fun newRadioTracks(
    tracks: List<Track>,
    queued: Set<String>,
    queuedKeys: Set<String> = emptySet(),
): List<Track> {
    val seenIds = queued.toMutableSet()
    val seenKeys = queuedKeys.toMutableSet()
    return tracks
        .sortedBy { if (isVideoVariantTitle(it.title)) 1 else 0 }
        .filter { track ->
            if (!seenIds.add(track.id)) return@filter false
            val key = radioSongKey(track.title, track.artist)
            if (key.isNotEmpty() && !seenKeys.add(key)) return@filter false
            true
        }
        .take(20)
}
