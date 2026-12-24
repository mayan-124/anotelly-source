package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import app.anotelly.core.ui.design.DsSize
import app.anotelly.core.ui.design.WidthClass

/**
 * Where the pieces of Desk go for a window width and handedness. Pure, so the
 * three width classes and the left-handed mirror are tested without a window (docs/features/desk-shell.md).
 */
data class ShellLayout(val widthClass: WidthClass, val leftHanded: Boolean, val widthDp: Float = Float.MAX_VALUE, val heightDp: Float = 0f) {
    private val PHONE_BELOW_DP get() = 600f

    /**
     * Sheets rise from the bottom over the page when the window is narrower than [SHEET_BESIDE_MIN_DP] or taller than wide
     * (a tablet in portrait); only a wide landscape window has room for a sheet beside the page.
     */
    val sheetOverPage: Boolean get() = widthDp < SHEET_BESIDE_MIN_DP || heightDp > widthDp

    val compact: Boolean get() = widthClass == WidthClass.Compact

    /** A phone, either way up: there is no room for bars over the page, so the page stands between them. */
    val phone: Boolean get() = minOf(widthDp, if (heightDp > 0f) heightDp else widthDp) < PHONE_BELOW_DP

    /**
     * Too narrow for the title beside the buttons at all: it moves to a second row under them. A phone in portrait keeps one
     * row, so the page gets the height; Share is in More there (see [compactDeskOverflow]).
     */
    val narrowTopBar: Boolean get() = widthDp < NARROW_TOP_BAR_DP

    /** True when the context bar, status row and top bar read right to left. */
    val mirrored: Boolean get() = leftHanded

    companion object {
        const val NARROW_TOP_BAR_DP = 360f

        /** Below this the title and all the buttons do not fit one row, so [TITLE_DP] is kept for the title. */
        const val PHONE_TOP_BAR_DP = 480f
        const val TITLE_DP = 96f

        const val SHEET_BESIDE_MIN_DP = 840f

        fun of(widthDp: Float, leftHanded: Boolean = false, heightDp: Float = 0f) = ShellLayout(WidthClass.of(widthDp), leftHanded, widthDp, heightDp)
    }
}

/** Fit the compact toolbar without shrinking its touch targets or losing access to an action. */
internal fun compactDeskOverflow(widthDp: Float, historyInTopBar: Boolean, canFind: Boolean, dockAllowed: Boolean, live: Boolean = false, shared: Boolean = false): List<String> {
    val actions = buildList {
        add("back")
        if (historyInTopBar) { add("undo"); add("redo") }
        if (canFind) add("find")
        add("pages")
        add("share")
        if (dockAllowed) add("sidePanel")
        add("more")
    }
    val title = if (widthDp in ShellLayout.NARROW_TOP_BAR_DP..<ShellLayout.PHONE_TOP_BAR_DP) ShellLayout.TITLE_DP else 0f
    val slots = ((widthDp - 2 * DeskLayout.MARGIN - title) / DsSize.touch.value).toInt().coerceAtLeast(2)
    // The switch for Beautify while writing always keeps its place.
    val count = (actions.size + (if (live) 1 else 0) - slots).coerceAtLeast(0)
    val moved = listOf("sidePanel", "share", "find", "redo", "undo", "pages").filter { it in actions }.take(count)
    // The shelf stands in the same row and has just room for its tools and colours: Share makes way for the switch.
    if (live && shared && widthDp < 1300f && "share" !in moved) return actions.filter { it in moved || it == "share" }
    // Keep the same order and shortcuts in More as in the top bar.
    return actions.filter { it in moved }
}

@Composable
internal fun ShellLayout.topBarOverflow(historyInTopBar: Boolean, canFind: Boolean, dockAllowed: Boolean, live: Boolean = false, shared: Boolean = false): List<String> {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
    val sides = with(density) { (insets.getLeft(this, direction) + insets.getRight(this, direction)).toDp().value }
    return compactDeskOverflow(widthDp - sides, historyInTopBar, canFind, dockAllowed, live, shared)
}

/** Stable IDs and the desktop minimum window dimensions. */
object ShellItems {
    const val CONTEXT_SLOT = "selectText"

    /** Windows: smallest window, in dp. */
    const val MIN_WINDOW_WIDTH_DP = 480
    const val MIN_WINDOW_HEIGHT_DP = 360
}
