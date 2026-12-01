package app.ytmdesk.android.ui

internal data class DeskWindowLayout(val sideNavigation: Boolean, val collectionColumns: Int) {
    companion object {
        const val NAV_WIDTH = 164
        const val MAX_CONTENT_WIDTH = 1240

        fun forSize(width: Float, height: Float): DeskWindowLayout {
            val wide = width >= 640f && width > height * 1.15f
            val pane = minOf(width - (if (wide) NAV_WIDTH else 0), MAX_CONTENT_WIDTH.toFloat())
            val columns = when {
                pane >= 920 -> 4
                pane >= 600 -> 3
                else -> 2
            }
            return DeskWindowLayout(wide, columns)
        }
    }
}
