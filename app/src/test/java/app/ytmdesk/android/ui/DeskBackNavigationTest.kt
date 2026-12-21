package app.ytmdesk.android.ui

import app.ytmdesk.android.catalog.LibraryCategory
import app.ytmdesk.android.catalog.MusicCollection
import org.junit.Assert.assertEquals
import org.junit.Test

class DeskBackNavigationTest {
    private fun col(id: String, title: String = id) = MusicCollection(
        id = id,
        title = title,
        subtitle = "",
        artwork = "",
    )

    @Test
    fun enforcesFullLayeredBackPriorityEndToEnd() {
        val artist = col("UC_ARTIST", "Artist")
        val album = col("MPRE_ALBUM", "Album")

        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_EXPLORE,
            collectionTrail = listOf(artist, album),
            expanded = true,
            lyricsPage = true,
            theaterMode = true,
            hasCurrentTrack = true,
            hasOpenDialogOrSheet = true,
        )

        // Layer 1: open dialog / context sheet
        assertEquals(DeskBackNavigation.Action.DismissOverlay, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)

        // Layer 2a: Theater mode overlay
        assertEquals(DeskBackNavigation.Action.CloseTheaterMode, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)

        // Layer 2b: Expanded Now Playing / Lyrics sheet
        assertEquals(DeskBackNavigation.Action.CollapsePlayer, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(listOf(artist, album), state.collectionTrail)

        // Layer 3: Pop detail back stack one level at a time
        assertEquals(DeskBackNavigation.Action.PopCollection, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(listOf(artist), state.collectionTrail)

        assertEquals(DeskBackNavigation.Action.PopCollection, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(emptyList<MusicCollection>(), state.collectionTrail)
        assertEquals(DeskBackNavigation.TAB_EXPLORE, state.tab)

        // Layer 4: Non-Home top-level tab returns to Home first
        assertEquals(DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(DeskBackNavigation.TAB_HOME, state.tab)

        // Layer 5: Home root with nothing open moves task to background gracefully
        assertEquals(DeskBackNavigation.Action.ExitToBackground, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun staleExpandedOrTheaterWithoutCurrentTrackDoesNotSwallowBack() {
        val state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_QUEUE,
            expanded = true,
            theaterMode = true,
            hasCurrentTrack = false,
        )
        assertEquals(DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun searchFocusClearsBeforeResettingQueryBeforeExitingHome() {
        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_HOME,
            searchFocused = true,
            hasSearchQuery = true,
        )

        assertEquals(DeskBackNavigation.Action.ClearSearchFocus, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)

        assertEquals(DeskBackNavigation.Action.ResetSearch, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)

        assertEquals(DeskBackNavigation.Action.ExitToBackground, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun collectionOpenedFromHomeSearchReturnsToSearchBeforeClearingSearch() {
        val album = col("MPRE_1", "Search Album")
        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_HOME,
            collectionTrail = listOf(album),
            hasSearchQuery = true,
        )

        assertEquals(DeskBackNavigation.Action.PopCollection, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(true, state.hasSearchQuery)

        assertEquals(DeskBackNavigation.Action.ResetSearch, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)

        assertEquals(DeskBackNavigation.Action.ExitToBackground, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun downloadsOpenedFromLibraryReturnsToLibraryThenHome() {
        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_RECENT,
            downloads = true,
            downloadsReturnToLibrary = true,
        )

        assertEquals(DeskBackNavigation.Action.ReturnToLibraryFromDownloads, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(DeskBackNavigation.TAB_LIBRARY, state.tab)
        assertEquals(true, state.library)
        assertEquals(false, state.downloads)

        assertEquals(DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(DeskBackNavigation.TAB_HOME, state.tab)
        assertEquals(false, state.library)
    }

    @Test
    fun downloadsToggledInsideRecentReturnsToRecentHistoryThenHome() {
        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_RECENT,
            downloads = true,
            downloadsReturnToLibrary = false,
        )

        assertEquals(DeskBackNavigation.Action.CloseDownloadsSubView, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(DeskBackNavigation.TAB_RECENT, state.tab)
        assertEquals(false, state.downloads)

        assertEquals(DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun libraryOverlayFromRecentReturnsToRecentBeforeHome() {
        var state = DeskBackNavigation.State(
            tab = DeskBackNavigation.TAB_RECENT,
            library = true,
            libraryCategory = LibraryCategory.Local,
        )

        assertEquals(DeskBackNavigation.Action.CloseLibraryOverlay, DeskBackNavigation.resolveBack(state))
        state = DeskBackNavigation.reduceBack(state)
        assertEquals(DeskBackNavigation.TAB_RECENT, state.tab)
        assertEquals(false, state.library)

        assertEquals(DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
    }

    @Test
    fun everyNonHomeTopLevelTabNavigatesToHomeFirst() {
        val nonHomeTabs = listOf(
            DeskBackNavigation.TAB_EXPLORE,
            DeskBackNavigation.TAB_LIBRARY,
            DeskBackNavigation.TAB_RECENT,
            DeskBackNavigation.TAB_QUEUE,
            DeskBackNavigation.TAB_DEVICES,
        )
        for (tab in nonHomeTabs) {
            val state = DeskBackNavigation.State(
                tab = tab,
                library = tab == DeskBackNavigation.TAB_LIBRARY,
            )
            assertEquals("Expected NavigateToHome for tab=$tab", DeskBackNavigation.Action.NavigateToHome, DeskBackNavigation.resolveBack(state))
        }
    }

    @Test
    fun pushCollectionDeduplicatesConsecutiveIdenticalEntries() {
        val a = col("A")
        val b = col("B")
        var trail = emptyList<MusicCollection>()
        trail = DeskBackNavigation.pushCollection(trail, a)
        trail = DeskBackNavigation.pushCollection(trail, a)
        assertEquals(listOf(a), trail)
        trail = DeskBackNavigation.pushCollection(trail, b)
        trail = DeskBackNavigation.pushCollection(trail, a)
        assertEquals(listOf(a, b, a), trail)
    }

    @Test
    fun contentRouteKeyPrioritizesExpandedAndCollectionsOverDevicesTab() {
        val artist = col("UC_1")
        assertEquals(
            "expanded",
            DeskBackNavigation.contentRouteKey(
                tab = DeskBackNavigation.TAB_DEVICES,
                expanded = true,
                hasCurrentTrack = true,
                library = false,
                collection = artist,
            ),
        )
        assertEquals(
            "library:UC_1",
            DeskBackNavigation.contentRouteKey(
                tab = DeskBackNavigation.TAB_DEVICES,
                expanded = false,
                hasCurrentTrack = true,
                library = false,
                collection = artist,
            ),
        )
        assertEquals(
            "tab:devices",
            DeskBackNavigation.contentRouteKey(
                tab = DeskBackNavigation.TAB_DEVICES,
                expanded = true,
                hasCurrentTrack = false,
                library = false,
                collection = null,
            ),
        )
    }

    @Test
    fun settingsBackPopsSectionThenClearsQueryThenCloses() {
        assertEquals(
            DeskBackNavigation.SettingsBackAction.PopSection,
            DeskBackNavigation.resolveSettingsBack(section = "外观", settingsQuery = "主题"),
        )
        assertEquals(
            DeskBackNavigation.SettingsBackAction.ClearQuery,
            DeskBackNavigation.resolveSettingsBack(section = "", settingsQuery = "主题"),
        )
        assertEquals(
            DeskBackNavigation.SettingsBackAction.CloseSettings,
            DeskBackNavigation.resolveSettingsBack(section = "", settingsQuery = ""),
        )
    }
}
