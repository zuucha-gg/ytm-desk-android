package app.ytmdesk.android.playback

import com.metrolist.innertubex.extraction.AudioQuality

internal enum class DownloadQuality(val label: String, val sourceQuality: AudioQuality) {
    Automatic("自动", AudioQuality.AUTO),
    Low("省空间", AudioQuality.LOW),
    High("高音质", AudioQuality.HIGH),
    Aac("AAC 优先", AudioQuality.MP4),
}
