package app.ytmdesk.android.catalog

import org.junit.Assert.*
import org.junit.Test

class ArtistSongsParserTest {
    @Test
    fun extractsBrowseIdAndParamsFromBottomEndpoint() {
        val json = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "title": { "runs": [{ "text": "Songs" }] },
                              "contents": [{
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "dQw4w9WgXcQ" }
                                }
                              }],
                              "bottomEndpoint": {
                                "browseEndpoint": {
                                  "browseId": "VLOLAK5uy_kArtistAllSongs123",
                                  "params": "ggMCCAI%3D"
                                }
                              }
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val endpoint = CatalogParser.artistSongsEndpoint(json)
        assertNotNull(endpoint)
        assertEquals("VLOLAK5uy_kArtistAllSongs123", endpoint!!.browseId)
        assertEquals("ggMCCAI%3D", endpoint.params)
    }

    @Test
    fun extractsMpadBrowseIdFromTitleNavigationEndpoint() {
        val json = """
            {
              "musicShelfRenderer": {
                "title": {
                  "runs": [{
                    "text": "歌曲",
                    "navigationEndpoint": {
                      "browseEndpoint": {
                        "browseId": "MPADUC1234567890",
                        "params": "artistSongsParam"
                      }
                    }
                  }]
                },
                "contents": [{
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "abcdefghijk" }
                  }
                }]
              }
            }
        """.trimIndent()

        val endpoint = CatalogParser.artistSongsEndpoint(json)
        assertEquals(ArtistSongsEndpoint("MPADUC1234567890", "artistSongsParam"), endpoint)
    }

    @Test
    fun extractsPlaylistFallbackFromWatchPlaylistEndpointAndHandlesMissing() {
        val watchJson = """
            {
              "musicShelfRenderer": {
                "contents": [{ "videoId": "abcdefghijk" }],
                "bottomEndpoint": {
                  "watchPlaylistEndpoint": {
                    "playlistId": "OLAK5uy_watchFallback99"
                  }
                }
              }
            }
        """.trimIndent()
        assertEquals(
            ArtistSongsEndpoint("VLOLAK5uy_watchFallback99", null),
            CatalogParser.artistSongsEndpoint(watchJson),
        )

        val noSongsEndpointJson = """
            {
              "musicShelfRenderer": {
                "title": { "runs": [{ "text": "Songs" }] },
                "contents": [{ "videoId": "abcdefghijk" }]
              }
            }
        """.trimIndent()
        assertNull(CatalogParser.artistSongsEndpoint(noSongsEndpointJson))
    }

    @Test
    fun mergeArtistSongsDeduplicatesPaginatedResultsAndFallsBackCleanly() {
        val page1 = listOf(
            Track("a1111111111", "Song A", "YOASOBI"),
            Track("b2222222222", "Song B", "YOASOBI"),
        )
        val page2 = listOf(
            Track("b2222222222", "Song B Duplicate", "YOASOBI"),
            Track("c3333333333", "Song C", "YOASOBI"),
        )
        val overview = listOf(
            Track("a1111111111", "Song A Preview", "YOASOBI"),
            Track("d4444444444", "Song D Extra", "YOASOBI"),
        )

        val merged = CatalogParser.mergeArtistSongs(page1 + page2, overview)
        assertEquals(
            listOf("a1111111111", "b2222222222", "c3333333333", "d4444444444"),
            merged.map { it.id },
        )
        assertEquals("Song B", merged[1].title)

        // Fallback when primary is empty
        val fallbackOnly = CatalogParser.mergeArtistSongs(emptyList(), overview)
        assertEquals(listOf("a1111111111", "d4444444444"), fallbackOnly.map { it.id })

        // Respects maxTracks cap
        val capped = CatalogParser.mergeArtistSongs(page1 + page2, overview, maxTracks = 2)
        assertEquals(listOf("a1111111111", "b2222222222"), capped.map { it.id })
    }
}
