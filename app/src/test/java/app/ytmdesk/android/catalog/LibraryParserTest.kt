package app.ytmdesk.android.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryParserTest {
    @Test fun keepsCollectionsSeparateFromTracksAndFindsContinuation() {
        val page = CatalogParser.page("""{"contents":[
            {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"My playlist"}]},
              "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://example.test/small.jpg","width":60},{"url":"https://example.test/cover.jpg","width":512}]}}},
              "navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLtest123"}}}},
            {"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"abcdefghijk"},
              "flexColumns":[{"runs":[{"text":"Song"}]},{"runs":[{"text":"Artist"}]}]}},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-page"}}}}
        ]}""")
        assertEquals(listOf("VLPLtest123"), page.collections.map { it.id })
        assertEquals("https://example.test/cover.jpg", page.collections.single().artwork)
        assertEquals(listOf("abcdefghijk"), page.tracks.map { it.id })
        assertEquals("next-page", page.continuation)
    }
}
