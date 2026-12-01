package app.ytmdesk.android.catalog

import org.junit.Assert.*
import org.junit.Test

class CatalogParserTest {
    @Test fun navigationCardsWithDifferentCategoryParametersStaySeparate() {
        val page = CatalogParser.page("""
            {"contents":[
              {"musicNavigationButtonRenderer":{"buttonText":{"simpleText":"Chill"},"clickCommand":{
                "browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"chill"}}}},
              {"musicNavigationButtonRenderer":{"buttonText":{"simpleText":"Focus"},"clickCommand":{
                "browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"focus"}}}},
              {"musicTwoRowItemRenderer":{"title":{"simpleText":"Artist"},"navigationEndpoint":{
                "browseEndpoint":{"browseId":"UC_example_artist"}}}}
            ]}
        """.trimIndent())
        assertEquals(listOf("Chill", "Focus", "Artist"), page.collections.map { it.title })
        assertEquals(listOf("chill", "focus", null), page.collections.map { it.browseParams })
    }

    @Test fun editablePlaylistKeepsServerRowIdForEditing() {
        val page = CatalogParser.page("""
            {"header":{"musicEditablePlaylistDetailHeaderRenderer":{}},"contents":[{
              "musicResponsiveListItemRenderer":{
                "playlistItemData":{"videoId":"abcdefghijk","playlistSetVideoId":"server-row-id"},
                "title":{"simpleText":"Song"}}}]}
        """.trimIndent())
        assertTrue(page.editable)
        assertEquals(mapOf("abcdefghijk" to "server-row-id"), page.playlistEntryIds)
    }
    @Test fun recapPlaylistsComeFromShelfAndCollectionNamesWithoutDuplicates() {
        val recap = MusicCollection("VLrecap", "Your top tracks", "")
        val named = MusicCollection("VLnamed", "2026 年度回顧", "")
        val unrelated = MusicCollection("VLother", "Discover Mix", "")
        val album = MusicCollection("MPREb_album", "Recap", "")
        val page = CatalogPage(emptyList(), listOf(recap, named, unrelated, album), null, listOf(
            CatalogShelf("Your 2026 Recap", emptyList(), listOf(recap, album)),
            CatalogShelf("Mixed for you", emptyList(), listOf(unrelated)),
        ))
        assertEquals(listOf(recap, named), page.recapPlaylists())
    }

    @Test fun homeKeepsServerShelfNamesAndMixCards() {
        val page = CatalogParser.page("""
            {"contents":{"sectionListRenderer":{"contents":[
              {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Speed Dial"}]}}},
                "contents":[{"musicTwoRowItemRenderer":{"title":{"simpleText":"Song"},"navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}]}},
              {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"simpleText":"Mixed for you"}}},
                "contents":[{"musicTwoRowItemRenderer":{"title":{"simpleText":"My Mix"},"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDCLAK5uy_sample"}}}}]}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-home"}}}}
            ]}}}
        """.trimIndent(), preserveShelves = true)
        assertEquals(listOf("Speed Dial", "Mixed for you"), page.shelves.map { it.title })
        assertEquals("abcdefghijk", page.shelves.first().tracks.single().id)
        assertEquals("VLRDCLAK5uy_sample", page.shelves[1].collections.single().id)
        assertEquals("next-home", page.continuation)
    }

    @Test fun searchSuggestionsUseTheNativeQueryAndDeduplicate() {
        assertEquals(listOf("song title", "another song"), CatalogParser.suggestions("""
            {"contents":[
              {"searchSuggestionRenderer":{"navigationEndpoint":{"searchEndpoint":{"query":"song title"}},"suggestion":{"simpleText":"Display title"}}},
              {"searchSuggestionRenderer":{"suggestion":{"runs":[{"text":"another "},{"text":"song"}]}}},
              {"searchSuggestionRenderer":{"suggestion":{"simpleText":"song title"}}},
              {"navigationEndpoint":{"searchEndpoint":{"query":"unrelated"}}}
            ]}
        """.trimIndent()))
    }

    @Test fun nativeMixQueueRowsHaveArtistAndCover() {
        val songs = CatalogParser.tracks("""
            {"contents":{"playlistPanelVideoRenderer":{"videoId":"abcdefghijk","title":{"simpleText":"Song"},
            "shortBylineText":{"simpleText":"Artist"},"thumbnail":{"thumbnails":[{"url":"https://example.com/cover.jpg"}]}}}}
        """.trimIndent())
        assertEquals(Track("abcdefghijk", "Song", "Artist", "https://example.com/cover.jpg"), songs.single())
    }
    @Test fun ignoresMenuVideosAndDeduplicatesSongs() {
        val row = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Song"}]},"subtitle":{"runs":[{"text":"Artist"}]},"navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}"""
        val tracks = CatalogParser.tracks("""{"contents":[$row,$row],"menu":{"watchEndpoint":{"videoId":"zyxwvutsrqp"}}}""")
        assertEquals(listOf(Track("abcdefghijk", "Song", "Artist")), tracks)
    }
    @Test fun parsesResponsiveRowsWithoutAddingNavigationMetadataToTitle() {
        val tracks = CatalogParser.tracks("""{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"abcdefghijk"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"曲名","navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"歌手"}]}}}]}}""")
        assertEquals("曲名", tracks.single().title)
        assertEquals("歌手", tracks.single().artist)
    }
    @Test fun albumsWithoutPlayableIdsAreNotSongs() {
        assertTrue(CatalogParser.tracks("""{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Album"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"MPREabc"}}}}""").isEmpty())
    }
    @Test fun albumTracksInheritHeaderArtworkAndArtistWhenRowOmitsThem() {
        val collection = MusicCollection("MPREb_sample", "Album", "Album", "https://example.com/other.jpg", "Other")
        val page = CatalogParser.page("""
            {"contents":[{"musicResponsiveHeaderRenderer":{
              "straplineTextOne":{"runs":[{"text":"Header artist"}]},
              "thumbnail":{"thumbnails":[{"url":"https://example.com/cover.jpg","width":256}]}
            }},{"musicShelfRenderer":{"contents":[{"musicResponsiveListItemRenderer":{
              "playlistItemData":{"videoId":"abcdefghijk"},
              "flexColumns":[{"text":{"runs":[{"text":"Song"}]}},{"text":{"runs":[{"text":"3:05"}]}}]
            }}]}}]}
        """.trimIndent(), albumTracksOnly = true, album = collection)
        assertEquals(Track("abcdefghijk", "Song", "Header artist", "https://example.com/cover.jpg"), page.tracks.single())
    }

    @Test fun upgradesGoogleArtworkUrlsToHighResolutionAndParsesCommentsAndProfile() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            upgradeArtworkUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj")
        )
        assertEquals(
            "https://yt3.ggpht.com/xyz=s1200-c-no",
            upgradeArtworkUrl("//yt3.ggpht.com/xyz=s88-c-k-c0x00ffffff-no-rj")
        )
        val commentsJson = """
            {"engagementPanels":[
              {"engagementPanelSectionListRenderer":{"panelIdentifier":"comment-item-section","content":{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"top-token"}}}}}}
            ],"contents":[]}
        """.trimIndent()
        assertEquals("top-token", CatalogParser.findCommentsContinuation(commentsJson, newestFirst = false))

        val payloadJson = """
            {"onResponseReceivedEndpoints":[
              {"reloadContinuationItemsCommand":{"continuationItems":[
                {"commentThreadRenderer":{"comment":{"commentRenderer":{
                  "commentId":"c1","authorText":{"runs":[{"text":"Alice"}]},
                  "contentText":{"runs":[{"text":"Great song!"}]},
                  "publishedTimeText":{"runs":[{"text":"2 days ago"}]},
                  "voteCount":{"simpleText":"42"},
                  "authorThumbnail":{"thumbnails":[{"url":"https://yt3.ggpht.com/ava=s48","width":48}]}
                }}}}
              ]}}
            ]}
        """.trimIndent()
        val parsed = CatalogParser.parseComments(payloadJson)
        assertEquals(1, parsed.comments.size)
        assertEquals("Alice", parsed.comments.single().author)
        assertEquals("Great song!", parsed.comments.single().text)
        assertEquals("42", parsed.comments.single().likes)
        assertEquals("https://yt3.ggpht.com/ava=s1200-c-no", parsed.comments.single().avatar)

        val profileJson = """
            {"actions":[{"getMultiPageMenuAction":{"menu":{"multiPageMenuRenderer":{"header":{"activeAccountHeaderRenderer":{
              "accountName":{"runs":[{"text":"Listener"}]},
              "channelHandle":{"runs":[{"text":"@listener"}]},
              "accountPhoto":{"thumbnails":[{"url":"https://yt3.ggpht.com/me=s64","width":64}]}
            }}}}}}]}
        """.trimIndent()
        val profile = CatalogParser.parseAccountProfile(profileJson)
        assertEquals("Listener", profile.name)
        assertEquals("@listener", profile.handle)
        assertEquals("https://yt3.ggpht.com/me=s1200-c-no", profile.avatar)
    }
}
