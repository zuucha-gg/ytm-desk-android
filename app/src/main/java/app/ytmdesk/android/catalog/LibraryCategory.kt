package app.ytmdesk.android.catalog

internal enum class LibraryCategory(val title: String, val id: String) {
    Playlists("歌单", "FEmusic_liked_playlists"),
    Albums("专辑", "FEmusic_liked_albums"),
    Songs("歌曲", "VLLM"),
    Artists("艺人", "FEmusic_library_corpus_artists"),
    Podcasts("播客", "FEmusic_library_non_music_audio_channels_list"),
    History("账号记录", "FEmusic_history"),
    Recap("Recap", "FEmusic_listening_review"),
    Local("本地音乐", "local"),
}
