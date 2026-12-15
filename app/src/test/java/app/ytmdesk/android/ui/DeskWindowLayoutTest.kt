package app.ytmdesk.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DeskWindowLayoutTest {
    @Test fun phoneAndNarrowSplitScreenKeepBottomNavigation() {
        assertEquals(DeskWindowLayout(false, 2), DeskWindowLayout.forSize(390f, 780f))
        assertEquals(DeskWindowLayout(false, 3), DeskWindowLayout.forSize(620f, 350f))
    }

    @Test fun shortLandscapeUsesCompactRail() {
        val layout = DeskWindowLayout.forSize(830f, 350f)
        assertEquals(76, layout.navWidth)
        assertEquals(DeskWindowLayout(true, 3, compactNav = true), layout)
    }

    @Test fun tabletLayoutUsesTheUsablePaneAfterInsetsAndSideNavigation() {
        assertEquals(DeskWindowLayout(false, 3), DeskWindowLayout.forSize(800f, 1100f))
        assertEquals(DeskWindowLayout(true, 3), DeskWindowLayout.forSize(800f, 560f))
        assertEquals(DeskWindowLayout(true, 4), DeskWindowLayout.forSize(1194f, 800f))
    }
}
