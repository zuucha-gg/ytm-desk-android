package app.ytmdesk.android

import android.content.Context
import app.ytmdesk.android.playback.DownloadQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class DeskOptions(
    val lyricsFollow: Boolean = true,
    val lyricsTranslation: Boolean = true,
    val lyricsRomanization: Boolean = true,
    val lyricsAnimation: Boolean = true,
    val lyricsTapToSeek: Boolean = true,
    val lyricsSize: Int = 100,
    val lyricsPrefetch: Boolean = true,
    val dailyBetterVerification: Boolean = true,
    val autoDesktopLyricsSync: Boolean = true,
            val shareMobileLibrary: Boolean = false,
    val discordRelay: Boolean = false,
    val musicAdFilter: Boolean = false,
    val sponsorBlock: Boolean = false,
    val phoneVolume: Float = 1f,
    val musicHaptics: Boolean = false,
    val hapticStrength: Int = 100,
    val offlineHapticTimeline: Boolean = true,
    val smartDownloads: Boolean = false,
    val externalDownloads: Boolean = false,
    val downloadQuality: DownloadQuality = DownloadQuality.Automatic,
    val syncAccountHistory: Boolean = false,
    // Next v0.9.3 parity additions
    val playbackSpeed: Float = 1f,
    val playbackPitch: Float = 0f,
    val reverbPreset: String = "off",
    val blockedArtists: Set<String> = emptySet(),
    val jumpToPlaying: Boolean = true,
    // System floating lyrics overlay (Android WindowManager)
    val overlayEnabled: Boolean = false,
    val overlayLocked: Boolean = false,
    val overlayAutoHideInApp: Boolean = true,
    val overlayFontSize: Int = 22,
    val overlayOpacity: Int = 92,
    val overlayBgOpacity: Int = 52,
    val overlayWidthPct: Int = 90,
    val overlayColorHex: String = "#FFFFFF",
    val overlayAlign: String = "center",
    val overlayShowTranslation: Boolean = true,
    val overlayShowRomanization: Boolean = true,
    val overlayX: Int = 0,
    val overlayY: Int = 140,
    // Floating Now Playing Widget
    val nowWidgetEnabled: Boolean = false,
    val nowWidgetLocked: Boolean = false,
    val nowWidgetWidthDp: Int = 270,
    val nowWidgetOpacity: Int = 92,
    val nowWidgetBgOpacity: Int = 85,
    val nowWidgetFontScale: Int = 100,
    val nowWidgetColorHex: String = "#FFFFFF",
    val nowWidgetShowCover: Boolean = true,
    val nowWidgetShowProgress: Boolean = true,
    val nowWidgetX: Int = 24,
    val nowWidgetY: Int = 260,
    val allowRemoteHost: Boolean = false,
    // Theme & Now Playing
    val appearanceMode: String = "system",
    val accentOverrideHex: String = "",
    val artworkAccent: Boolean = true,
    val cornerRadiusDp: Int = 14,
    val coverBackdropMode: String = "theme",
    val showClock: Boolean = false,
    val clockFormat24h: Boolean = true,
    // Queue & Playback
    val preventDuplicates: Boolean = true,
    val persistentShuffle: Boolean = false,
    val autoplaySimilar: Boolean = true,
    // Network & Proxy
    val proxyUrl: String = "",
    // Discord Rich Presence
    val discordHideDetails: Boolean = false,
    val discordShowCover: Boolean = true,
    val discordShowProgress: Boolean = true,
    val discordLine1: String = "{title}",
    val discordLine2: String = "{artist}",
    val discordLine3: String = "{album}",
    // Local Device Music SAF folders
    val localMusicFolders: Set<String> = emptySet(),
    // Audio DSP, Crossfade & Sleep Timer (Limusic parity)
    val vocalRemoval: Boolean = false,
    val loudnessNormalization: Boolean = false,
    val skipSilence: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val crossfadeSkipSameAlbum: Boolean = true,
    val sleepFadeOut: Boolean = true,
    // Player Styles, Video & Custom Fonts
    val playerStyle: String = "classic",
    val wavyProgressBar: Boolean = true,
    val animatedArtwork: Boolean = true,
    val preferVideo: Boolean = false,
    val presetFont: String = "system",
    val customBodyFontPath: String = "",
    val customHeadingFontPath: String = "",
    // Downloads, Home & Updates
    val wifiOnlyDownloads: Boolean = false,
    val autoDownloadLiked: Boolean = false,
    val offlineMode: Boolean = false,
    val pinnedShortcuts: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val homeSectionOrder: String = "quick,shortcuts,home,recent,charts",
    val hiddenHomeSections: Set<String> = emptySet(),
    val homeCardSize: String = "medium",
    val includeBetaUpdates: Boolean = false,
    val pureBlack: Boolean = false,
    val miniPlayerStyle: String = "default",
    val lyricsAnimationStyle: String = "glow",
    val slimNavBar: Boolean = false,
    val ambientGlow: Boolean = true,
    val performanceMode: Boolean = false,
)

internal class DeskPreferences(context: Context) {
    // Keep the dialog's existing translation and romanization choices.
    private val prefs = context.getSharedPreferences("lyric-display", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(DeskOptions(
        lyricsFollow = prefs.getBoolean("follow", true),
        lyricsTranslation = prefs.getBoolean("translation", true),
        lyricsRomanization = prefs.getBoolean("romanization", true),
        lyricsAnimation = prefs.getBoolean("sweep", true),
        lyricsTapToSeek = prefs.getBoolean("tapToSeek", true),
        lyricsSize = prefs.getInt("scale", 100).coerceIn(80, 160),
        lyricsPrefetch = prefs.getBoolean("prefetch", true),
        dailyBetterVerification = prefs.getBoolean("dailyBetterVerification", true),
        autoDesktopLyricsSync = prefs.getBoolean("autoDesktopLyricsSync", true),
            shareMobileLibrary = prefs.getBoolean("shareMobileLibrary", false),
        discordRelay = prefs.getBoolean("discordRelay", false),
        musicAdFilter = prefs.getBoolean("musicAdFilter", false),
        sponsorBlock = prefs.getBoolean("sponsorBlock", false),
        phoneVolume = prefs.getFloat("phoneVolume", 1f).coerceIn(0f, 1f),
        musicHaptics = prefs.getBoolean("musicHaptics", false),
        hapticStrength = prefs.getInt("hapticStrength", 100).coerceIn(40, 160),
        offlineHapticTimeline = prefs.getBoolean("offlineHapticTimeline", true),
        smartDownloads = prefs.getBoolean("smartDownloads", false),
        externalDownloads = prefs.getBoolean("externalDownloads", false),
        downloadQuality = DownloadQuality.entries.firstOrNull { it.name == prefs.getString("downloadQuality", null) }
            ?: DownloadQuality.Automatic,
        syncAccountHistory = prefs.getBoolean("syncAccountHistory", false),
        playbackSpeed = prefs.getFloat("playbackSpeed", 1f).coerceIn(0.25f, 2.0f),
        playbackPitch = prefs.getFloat("playbackPitch", 0f).coerceIn(-12f, 12f),
        reverbPreset = prefs.getString("reverbPreset", "off")?.takeIf { it in setOf("off", "room", "hall") } ?: "off",
        blockedArtists = prefs.getStringSet("blockedArtists", emptySet()).orEmpty().toSet(),
        jumpToPlaying = prefs.getBoolean("jumpToPlaying", true),
        overlayEnabled = prefs.getBoolean("overlayEnabled", false),
        overlayLocked = prefs.getBoolean("overlayLocked", false),
        overlayAutoHideInApp = prefs.getBoolean("overlayAutoHideInApp", true),
        overlayFontSize = prefs.getInt("overlayFontSize", 22).coerceIn(14, 48),
        overlayOpacity = prefs.getInt("overlayOpacity", 92).coerceIn(30, 100),
        overlayBgOpacity = prefs.getInt("overlayBgOpacity", 52).coerceIn(0, 95),
        overlayWidthPct = prefs.getInt("overlayWidthPct", 90).coerceIn(55, 100),
        overlayColorHex = prefs.getString("overlayColorHex", "#FFFFFF")?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "#FFFFFF",
        overlayAlign = prefs.getString("overlayAlign", "center")?.takeIf { it in setOf("left", "center", "right") } ?: "center",
        overlayShowTranslation = prefs.getBoolean("overlayShowTranslation", true),
        overlayShowRomanization = prefs.getBoolean("overlayShowRomanization", true),
        overlayX = prefs.getInt("overlayX", 0),
        overlayY = prefs.getInt("overlayY", 140),
        nowWidgetEnabled = prefs.getBoolean("nowWidgetEnabled", false),
        nowWidgetLocked = prefs.getBoolean("nowWidgetLocked", false),
        nowWidgetWidthDp = prefs.getInt("nowWidgetWidthDp", 270).coerceIn(210, 420),
        nowWidgetOpacity = prefs.getInt("nowWidgetOpacity", 92).coerceIn(30, 100),
        nowWidgetBgOpacity = prefs.getInt("nowWidgetBgOpacity", 85).coerceIn(0, 100),
        nowWidgetFontScale = prefs.getInt("nowWidgetFontScale", 100).coerceIn(80, 140),
        nowWidgetColorHex = prefs.getString("nowWidgetColorHex", "#FFFFFF")?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "#FFFFFF",
        nowWidgetShowCover = prefs.getBoolean("nowWidgetShowCover", true),
        nowWidgetShowProgress = prefs.getBoolean("nowWidgetShowProgress", true),
        nowWidgetX = prefs.getInt("nowWidgetX", 24),
        nowWidgetY = prefs.getInt("nowWidgetY", 260),
        allowRemoteHost = prefs.getBoolean("allowRemoteHost", false),
        appearanceMode = prefs.getString("appearanceMode", "system")?.takeIf { it in setOf("system", "dark", "light") } ?: "system",
        accentOverrideHex = prefs.getString("accentOverrideHex", "")?.takeIf { it.isEmpty() || it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "",
        artworkAccent = prefs.getBoolean("artworkAccent", true),
        cornerRadiusDp = prefs.getInt("cornerRadiusDp", 14).coerceIn(8, 28),
        coverBackdropMode = prefs.getString("coverBackdropMode", "theme")?.takeIf { it in setOf("theme", "on", "off") } ?: "theme",
        showClock = prefs.getBoolean("showClock", false),
        clockFormat24h = prefs.getBoolean("clockFormat24h", true),
        preventDuplicates = prefs.getBoolean("preventDuplicates", true),
        persistentShuffle = prefs.getBoolean("persistentShuffle", false),
        autoplaySimilar = prefs.getBoolean("autoplaySimilar", true),
        proxyUrl = prefs.getString("proxyUrl", "").orEmpty().trim(),
        discordHideDetails = prefs.getBoolean("discordHideDetails", false),
        discordShowCover = prefs.getBoolean("discordShowCover", true),
        discordShowProgress = prefs.getBoolean("discordShowProgress", true),
        discordLine1 = prefs.getString("discordLine1", "{title}").orEmpty().ifBlank { "{title}" },
        discordLine2 = prefs.getString("discordLine2", "{artist}").orEmpty().ifBlank { "{artist}" },
        discordLine3 = prefs.getString("discordLine3", "{album}").orEmpty().ifBlank { "{album}" },
        localMusicFolders = prefs.getStringSet("localMusicFolders", emptySet()).orEmpty().toSet(),
        vocalRemoval = prefs.getBoolean("vocalRemoval", false),
        loudnessNormalization = prefs.getBoolean("loudnessNormalization", false),
        skipSilence = prefs.getBoolean("skipSilence", false),
        crossfadeSeconds = prefs.getInt("crossfadeSeconds", 0).coerceIn(0, 12),
        crossfadeSkipSameAlbum = prefs.getBoolean("crossfadeSkipSameAlbum", true),
        sleepFadeOut = prefs.getBoolean("sleepFadeOut", true),
        playerStyle = prefs.getString("playerStyle", "classic")?.takeIf { it in setOf("classic", "expressive", "immersive") } ?: "classic",
        wavyProgressBar = prefs.getBoolean("wavyProgressBar", true),
        animatedArtwork = prefs.getBoolean("animatedArtwork", true),
        preferVideo = prefs.getBoolean("preferVideo", false),
        presetFont = prefs.getString("presetFont", "system")
            ?.takeIf { it in setOf("system", "sans", "serif", "rounded", "condensed", "mono", "cursive") } ?: "system",
        customBodyFontPath = prefs.getString("customBodyFontPath", "").orEmpty(),
        customHeadingFontPath = prefs.getString("customHeadingFontPath", "").orEmpty(),
        wifiOnlyDownloads = prefs.getBoolean("wifiOnlyDownloads", false),
        autoDownloadLiked = prefs.getBoolean("autoDownloadLiked", false),
        offlineMode = prefs.getBoolean("offlineMode", false),
        pinnedShortcuts = prefs.getString("pinnedShortcuts", "").orEmpty().split('\n').filter { it.isNotBlank() },
        searchHistory = prefs.getString("searchHistory", "").orEmpty().split('\n').filter { it.isNotBlank() }.take(20),
        homeSectionOrder = prefs.getString("homeSectionOrder", "quick,shortcuts,home,recent,charts").orEmpty().ifBlank { "quick,shortcuts,home,recent,charts" },
        hiddenHomeSections = prefs.getStringSet("hiddenHomeSections", emptySet()).orEmpty().toSet(),
        homeCardSize = prefs.getString("homeCardSize", "medium")?.takeIf { it in setOf("small", "medium", "large") } ?: "medium",
        includeBetaUpdates = prefs.getBoolean("includeBetaUpdates", false),
        pureBlack = prefs.getBoolean("pureBlack", false),
        miniPlayerStyle = prefs.getString("miniPlayerStyle", "default")?.takeIf { it in setOf("default", "transparent", "blur", "pure-black") } ?: "default",
        lyricsAnimationStyle = prefs.getString("lyricsAnimationStyle", "glow")?.takeIf { it in setOf("none", "fade", "glow", "karaoke", "apple") } ?: "glow",
        slimNavBar = prefs.getBoolean("slimNavBar", false),
        ambientGlow = prefs.getBoolean("ambientGlow", true),
        performanceMode = prefs.getBoolean("performanceMode", false),
    ))
    val state = mutable.asStateFlow()

    init {
        app.ytmdesk.android.core.ProxyConfig.currentProxyUrl = mutable.value.proxyUrl
    }

    private val offsetUpdates = MutableStateFlow(0)
    val lyricOffsetUpdates = offsetUpdates.asStateFlow()

    fun lyricOffset(track: String, source: String) = prefs.getInt("offset:$track:$source", 0)

    fun setLyricOffset(track: String, source: String, ms: Int) {
        val key = "offset:$track:$source"
        val editor = prefs.edit()
        if (ms == 0) editor.remove(key) else editor.putInt(key, ms.coerceIn(-30_000, 30_000))
        editor.apply()
        offsetUpdates.value += 1
    }

    fun update(change: (DeskOptions) -> DeskOptions) {
        val raw = change(mutable.value)
        val options = raw.copy(
            lyricsSize = raw.lyricsSize.coerceIn(80, 160),
            playbackSpeed = raw.playbackSpeed.coerceIn(0.25f, 2.0f),
            playbackPitch = raw.playbackPitch.coerceIn(-12f, 12f),
            reverbPreset = raw.reverbPreset.takeIf { it in setOf("off", "room", "hall") } ?: "off",
            overlayFontSize = raw.overlayFontSize.coerceIn(14, 48),
            overlayOpacity = raw.overlayOpacity.coerceIn(30, 100),
            overlayBgOpacity = raw.overlayBgOpacity.coerceIn(0, 95),
            overlayWidthPct = raw.overlayWidthPct.coerceIn(55, 100),
            overlayColorHex = raw.overlayColorHex.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "#FFFFFF",
            overlayAlign = raw.overlayAlign.takeIf { it in setOf("left", "center", "right") } ?: "center",
            nowWidgetWidthDp = raw.nowWidgetWidthDp.coerceIn(210, 420),
            nowWidgetOpacity = raw.nowWidgetOpacity.coerceIn(30, 100),
            nowWidgetBgOpacity = raw.nowWidgetBgOpacity.coerceIn(0, 100),
            nowWidgetFontScale = raw.nowWidgetFontScale.coerceIn(80, 140),
            nowWidgetColorHex = raw.nowWidgetColorHex.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "#FFFFFF",
            appearanceMode = raw.appearanceMode.takeIf { it in setOf("system", "dark", "light") } ?: "system",
            accentOverrideHex = raw.accentOverrideHex.takeIf { it.isEmpty() || it.matches(Regex("#[0-9a-fA-F]{6}")) } ?: "",
            cornerRadiusDp = raw.cornerRadiusDp.coerceIn(8, 28),
            coverBackdropMode = raw.coverBackdropMode.takeIf { it in setOf("theme", "on", "off") } ?: "theme",
            proxyUrl = raw.proxyUrl.trim(),
            discordLine1 = raw.discordLine1.ifBlank { "{title}" },
            discordLine2 = raw.discordLine2.ifBlank { "{artist}" },
            discordLine3 = raw.discordLine3.ifBlank { "{album}" },
            crossfadeSeconds = raw.crossfadeSeconds.coerceIn(0, 12),
            playerStyle = raw.playerStyle.takeIf { it in setOf("classic", "expressive", "immersive") } ?: "classic",
            homeCardSize = raw.homeCardSize.takeIf { it in setOf("small", "medium", "large") } ?: "medium",
        )
        if (options == mutable.value) return
        app.ytmdesk.android.core.ProxyConfig.currentProxyUrl = options.proxyUrl
        mutable.value = options
        prefs.edit()
            .putBoolean("follow", options.lyricsFollow)
            .putBoolean("translation", options.lyricsTranslation)
            .putBoolean("romanization", options.lyricsRomanization)
            .putBoolean("sweep", options.lyricsAnimation)
            .putBoolean("tapToSeek", options.lyricsTapToSeek)
            .putInt("scale", options.lyricsSize)
            .putBoolean("prefetch", options.lyricsPrefetch)
            .putBoolean("dailyBetterVerification", options.dailyBetterVerification)
            .putBoolean("autoDesktopLyricsSync", options.autoDesktopLyricsSync)
            .putBoolean("shareMobileLibrary", options.shareMobileLibrary)
            .putBoolean("discordRelay", options.discordRelay)
            .putBoolean("musicAdFilter", options.musicAdFilter)
            .putBoolean("sponsorBlock", options.sponsorBlock)
            .putFloat("phoneVolume", options.phoneVolume)
            .putBoolean("musicHaptics", options.musicHaptics)
            .putInt("hapticStrength", options.hapticStrength)
            .putBoolean("offlineHapticTimeline", options.offlineHapticTimeline)
            .putBoolean("smartDownloads", options.smartDownloads)
            .putBoolean("externalDownloads", options.externalDownloads)
            .putString("downloadQuality", options.downloadQuality.name)
            .putBoolean("syncAccountHistory", options.syncAccountHistory)
            .putFloat("playbackSpeed", options.playbackSpeed)
            .putFloat("playbackPitch", options.playbackPitch)
            .putString("reverbPreset", options.reverbPreset)
            .putStringSet("blockedArtists", options.blockedArtists.toSet())
            .putBoolean("jumpToPlaying", options.jumpToPlaying)
            .putBoolean("overlayEnabled", options.overlayEnabled)
            .putBoolean("overlayLocked", options.overlayLocked)
            .putBoolean("overlayAutoHideInApp", options.overlayAutoHideInApp)
            .putInt("overlayFontSize", options.overlayFontSize)
            .putInt("overlayOpacity", options.overlayOpacity)
            .putInt("overlayBgOpacity", options.overlayBgOpacity)
            .putInt("overlayWidthPct", options.overlayWidthPct)
            .putString("overlayColorHex", options.overlayColorHex)
            .putString("overlayAlign", options.overlayAlign)
            .putBoolean("overlayShowTranslation", options.overlayShowTranslation)
            .putBoolean("overlayShowRomanization", options.overlayShowRomanization)
            .putInt("overlayX", options.overlayX)
            .putInt("overlayY", options.overlayY)
            .putBoolean("nowWidgetEnabled", options.nowWidgetEnabled)
            .putBoolean("nowWidgetLocked", options.nowWidgetLocked)
            .putInt("nowWidgetWidthDp", options.nowWidgetWidthDp)
            .putInt("nowWidgetOpacity", options.nowWidgetOpacity)
            .putInt("nowWidgetBgOpacity", options.nowWidgetBgOpacity)
            .putInt("nowWidgetFontScale", options.nowWidgetFontScale)
            .putString("nowWidgetColorHex", options.nowWidgetColorHex)
            .putBoolean("nowWidgetShowCover", options.nowWidgetShowCover)
            .putBoolean("nowWidgetShowProgress", options.nowWidgetShowProgress)
            .putInt("nowWidgetX", options.nowWidgetX)
            .putInt("nowWidgetY", options.nowWidgetY)
            .putBoolean("allowRemoteHost", options.allowRemoteHost)
            .putString("appearanceMode", options.appearanceMode)
            .putString("accentOverrideHex", options.accentOverrideHex)
            .putBoolean("artworkAccent", options.artworkAccent)
            .putInt("cornerRadiusDp", options.cornerRadiusDp)
            .putString("coverBackdropMode", options.coverBackdropMode)
            .putBoolean("showClock", options.showClock)
            .putBoolean("clockFormat24h", options.clockFormat24h)
            .putBoolean("preventDuplicates", options.preventDuplicates)
            .putBoolean("persistentShuffle", options.persistentShuffle)
            .putBoolean("autoplaySimilar", options.autoplaySimilar)
            .putString("proxyUrl", options.proxyUrl)
            .putBoolean("discordHideDetails", options.discordHideDetails)
            .putBoolean("discordShowCover", options.discordShowCover)
            .putBoolean("discordShowProgress", options.discordShowProgress)
            .putString("discordLine1", options.discordLine1)
            .putString("discordLine2", options.discordLine2)
            .putString("discordLine3", options.discordLine3)
            .putStringSet("localMusicFolders", options.localMusicFolders.toSet())
            .putBoolean("vocalRemoval", options.vocalRemoval)
            .putBoolean("loudnessNormalization", options.loudnessNormalization)
            .putBoolean("skipSilence", options.skipSilence)
            .putInt("crossfadeSeconds", options.crossfadeSeconds)
            .putBoolean("crossfadeSkipSameAlbum", options.crossfadeSkipSameAlbum)
            .putBoolean("sleepFadeOut", options.sleepFadeOut)
            .putString("playerStyle", options.playerStyle)
            .putBoolean("wavyProgressBar", options.wavyProgressBar)
            .putBoolean("animatedArtwork", options.animatedArtwork)
            .putBoolean("preferVideo", options.preferVideo)
            .putString("presetFont", options.presetFont)
            .putString("customBodyFontPath", options.customBodyFontPath)
            .putString("customHeadingFontPath", options.customHeadingFontPath)
            .putBoolean("wifiOnlyDownloads", options.wifiOnlyDownloads)
            .putBoolean("autoDownloadLiked", options.autoDownloadLiked)
            .putBoolean("offlineMode", options.offlineMode)
            .putString("pinnedShortcuts", options.pinnedShortcuts.joinToString("\n"))
            .putString("searchHistory", options.searchHistory.take(20).joinToString("\n"))
            .putString("homeSectionOrder", options.homeSectionOrder)
            .putStringSet("hiddenHomeSections", options.hiddenHomeSections.toSet())
            .putString("homeCardSize", options.homeCardSize)
            .putBoolean("includeBetaUpdates", options.includeBetaUpdates)
            .putBoolean("pureBlack", options.pureBlack)
            .putString("miniPlayerStyle", options.miniPlayerStyle)
            .putString("lyricsAnimationStyle", options.lyricsAnimationStyle)
            .putBoolean("slimNavBar", options.slimNavBar)
            .putBoolean("ambientGlow", options.ambientGlow)
            .putBoolean("performanceMode", options.performanceMode)
            .apply()
    }
}
