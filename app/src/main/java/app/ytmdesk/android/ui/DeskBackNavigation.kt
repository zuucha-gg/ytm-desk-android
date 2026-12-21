package app.ytmdesk.android.ui

import app.ytmdesk.android.catalog.LibraryCategory
import app.ytmdesk.android.catalog.MusicCollection

/**
 * Pure, testable Android back-navigation state and priority resolver for DeskApp.
 *
 * Enforces deterministic 5-layer back priority:
 * 1. Dismiss open dialogs / context menus / bottom sheets / active search focus or query.
 * 2. Collapse expanded full-screen Theater Mode / Now Playing / Lyrics sheet before popping underlying pages.
 * 3. Pop detail/sub-screens (collections trail, library overlay, downloads sub-view) via a clean back stack.
 * 4. From a non-Home top-level tab, navigate back to the Home tab first.
 * 5. On Home root with nothing open, move task to background gracefully without killing playback.
 */
internal object DeskBackNavigation {
    const val TAB_HOME = "首页"
    const val TAB_EXPLORE = "探索"
    const val TAB_LIBRARY = "音乐库"
    const val TAB_RECENT = "最近"
    const val TAB_QUEUE = "队列"
    const val TAB_DEVICES = "设备"

    data class State(
        val tab: String = TAB_HOME,
        val library: Boolean = false,
        val libraryCategory: LibraryCategory = LibraryCategory.Playlists,
        val downloads: Boolean = false,
        val downloadsReturnToLibrary: Boolean = false,
        val collectionTrail: List<MusicCollection> = emptyList(),
        val expanded: Boolean = false,
        val lyricsPage: Boolean = false,
        val theaterMode: Boolean = false,
        val hasCurrentTrack: Boolean = false,
        val searchFocused: Boolean = false,
        val hasSearchQuery: Boolean = false,
        val hasOpenDialogOrSheet: Boolean = false,
    ) {
        val currentCollection: MusicCollection? get() = collectionTrail.lastOrNull()
        val theaterActive: Boolean get() = theaterMode && hasCurrentTrack
        val playerExpanded: Boolean get() = expanded && hasCurrentTrack
        val onHome: Boolean get() = tab == TAB_HOME && !playerExpanded && !library && currentCollection == null
        val isLibraryOverlay: Boolean get() = library && tab != TAB_LIBRARY
    }

    sealed interface Action {
        data object DismissOverlay : Action
        data object CloseTheaterMode : Action
        data object CollapsePlayer : Action
        data object PopCollection : Action
        data object CloseLibraryOverlay : Action
        data object ReturnToLibraryFromDownloads : Action
        data object CloseDownloadsSubView : Action
        data object ClearSearchFocus : Action
        data object ResetSearch : Action
        data object NavigateToHome : Action
        data object ExitToBackground : Action
    }

    enum class SettingsBackAction {
        PopSection,
        ClearQuery,
        CloseSettings,
    }

    /**
     * Resolves the next back action following strict layered priority.
     */
    fun resolveBack(state: State): Action = when {
        // Layer 1a: Dialogs / context menus / bottom sheets
        state.hasOpenDialogOrSheet -> Action.DismissOverlay

        // Layer 2: Collapse full-screen Theater Mode and expanded Now Playing / Lyrics sheet
        state.theaterActive -> Action.CloseTheaterMode
        state.playerExpanded -> Action.CollapsePlayer

        // Layer 3: Pop detail / sub-screens through a clean back stack
        state.collectionTrail.isNotEmpty() -> Action.PopCollection
        state.isLibraryOverlay -> Action.CloseLibraryOverlay
        state.tab == TAB_RECENT && state.downloads && state.downloadsReturnToLibrary -> Action.ReturnToLibraryFromDownloads
        state.tab == TAB_RECENT && state.downloads -> Action.CloseDownloadsSubView

        // Layer 1b: Active search focus or search query on Home
        state.onHome && state.searchFocused -> Action.ClearSearchFocus
        state.onHome && state.hasSearchQuery -> Action.ResetSearch

        // Layer 4: Non-Home top-level tab returns to Home first
        state.tab != TAB_HOME -> Action.NavigateToHome

        // Layer 5: Home root with nothing open -> move task to background gracefully
        else -> Action.ExitToBackground
    }

    /**
     * Applies a resolved [Action] to produce the next [State].
     */
    fun reduceBack(state: State, action: Action = resolveBack(state)): State = when (action) {
        Action.DismissOverlay -> state.copy(hasOpenDialogOrSheet = false)
        Action.CloseTheaterMode -> state.copy(theaterMode = false)
        Action.CollapsePlayer -> state.copy(expanded = false)
        Action.PopCollection -> state.copy(collectionTrail = state.collectionTrail.dropLast(1))
        Action.CloseLibraryOverlay -> state.copy(library = false)
        Action.ReturnToLibraryFromDownloads -> state.copy(
            tab = TAB_LIBRARY,
            library = true,
            downloads = false,
            downloadsReturnToLibrary = false,
        )
        Action.CloseDownloadsSubView -> state.copy(downloads = false, downloadsReturnToLibrary = false)
        Action.ClearSearchFocus -> state.copy(searchFocused = false)
        Action.ResetSearch -> state.copy(searchFocused = false, hasSearchQuery = false)
        Action.NavigateToHome -> state.copy(
            tab = TAB_HOME,
            library = false,
            downloads = false,
            downloadsReturnToLibrary = false,
            collectionTrail = emptyList(),
        )
        Action.ExitToBackground -> state
    }

    /**
     * Pushes a collection onto the detail back stack, avoiding consecutive duplicate entries.
     */
    fun pushCollection(trail: List<MusicCollection>, item: MusicCollection): List<MusicCollection> {
        if (trail.lastOrNull()?.key == item.key) return trail
        return trail + item
    }

    /**
     * Computes the content route key with consistent layer precedence:
     * expanded player > collection/library > devices > explore > active tab.
     */
    fun contentRouteKey(
        tab: String,
        expanded: Boolean,
        hasCurrentTrack: Boolean,
        library: Boolean,
        collection: MusicCollection?,
    ): String = when {
        expanded && hasCurrentTrack -> "expanded"
        collection != null || library -> "library:${collection?.id.orEmpty()}"
        tab == TAB_DEVICES -> "tab:devices"
        tab == TAB_EXPLORE -> "tab:explore"
        else -> "tab:$tab"
    }

    /**
     * Resolves back navigation inside DeskSettingsPage.
     */
    fun resolveSettingsBack(section: String, settingsQuery: String): SettingsBackAction = when {
        section.isNotEmpty() -> SettingsBackAction.PopSection
        settingsQuery.isNotEmpty() -> SettingsBackAction.ClearQuery
        else -> SettingsBackAction.CloseSettings
    }
}
