package app.lawnchair.x

import kotlin.math.abs
import kotlin.math.floor

/** Only accept the half steps we can faithfully reproduce on the home screen. */
object Transfer {
    fun offset(x: Double, y: Double): Int {
        fun half(v: Double) = if (abs(v - floor(v) - 0.5) < 0.001) 1 else 0
        return 4 + half(x) + half(y) * 3
    }

    /** Lawnchair stores the page and slot in one rank. Some exports already flatten x. */
    fun dockRank(page: Int, x: Int, columns: Int): Int? {
        if (columns !in 1..10 || page !in 0..4 || x < 0) return null
        if (x >= columns) return x.takeIf { page == 0 && x < 5 * columns }
        return page * columns + x
    }

    fun token(value: String): String? {
        val token = value.trim().uppercase()
        return actions.firstOrNull {
            token == it || token.endsWith("/$it") || token.endsWith(":$it") ||
                token.contains("/$it;") || token.contains("=$it;") || token.contains("%3A$it;")
        }
    }

    private val actions = listOf(
        "APP_DRAWER", "DRAWER", "ALL_APPS", "APP_SEARCH", "DRAWER_SEARCH", "EXPAND_STATUS_BAR",
        "EXPAND_STATUS_SETTINGS_BAR", "SHOW_RECENT_APPS", "SCREEN_OFF", "SEARCH", "NONE",
    )
}
