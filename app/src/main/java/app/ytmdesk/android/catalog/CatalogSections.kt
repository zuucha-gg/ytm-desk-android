package app.ytmdesk.android.catalog

internal enum class SearchSection(val title: String, val params: String?) {
    All("全部", null),
    Songs("歌曲", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    Albums("专辑", "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    Artists("艺人", "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
    Playlists("歌单", "EgeKAQQoAEABagoQAxAEEAoQCRAF"),
    Videos("视频", "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
    Podcasts("播客", "EgWKAQJQAWoKEAkQChAFEAMQBA%3D%3D"),
}

internal enum class ExploreSection(val title: String, val id: String) {
    Discover("发现", "FEmusic_explore"),
    Releases("新发行", "FEmusic_new_releases_albums"),
    Charts("排行榜", "FEmusic_charts"),
    Genres("曲风与情境", "FEmusic_moods_and_genres"),
    Podcasts("播客", "FEmusic_podcasts"),
}
