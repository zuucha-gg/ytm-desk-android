package app.ytmdesk.android.ui

internal data class DeskWindowLayout(
    val sideNavigation: Boolean,
    val collectionColumns: Int,
    val compactNav: Boolean = false,
) {
    val navWidth: Int get() = if (compactNav) COMPACT_NAV_WIDTH else NAV_WIDTH

    companion object {
        const val NAV_WIDTH = 164
        const val COMPACT_NAV_WIDTH = 76
        const val MAX_CONTENT_WIDTH = 1240

        fun forSize(width: Float, height: Float): DeskWindowLayout {
            val wide = width >= 640f && width > height * 1.15f
            val compactNav = wide && height < 480f
            val navW = if (!wide) 0 else if (compactNav) COMPACT_NAV_WIDTH else NAV_WIDTH
            val pane = minOf(width - navW, MAX_CONTENT_WIDTH.toFloat())
            val columns = when {
                pane >= 920 -> 4
                pane >= 600 -> 3
                else -> 2
            }
            return DeskWindowLayout(wide, columns, compactNav)
        }
    }
}
