package app.anotelly.core.ui.shell

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.anotelly.core.ui.ShelfEdge

/**
 * Where the pieces of the Desk layout go for a window size, a dock edge and the number of tools (dp). Pure, so every edge
 * and size is tested without a window (docs/features/desk-shell.md 4).
 */
data class DeskLayout(
    val edge: ShelfEdge,
    /** The top bar and the shelf share one row (Top edge, wide window). */
    val mergedTopBar: Boolean,
    /** The page chip, zoom chip and Focus button are in the shelf; otherwise in a status row under the page. */
    val chipsInShelf: Boolean,
    /** The shelf has Undo and Redo; when they do not fit they are in the top bar instead. */
    val undoRedoInShelf: Boolean,
    /** A button's hit size: 48 for a finger, 40 for a mouse. */
    val cell: Float,
    /** A tool's size along the shelf: its width in a row, its height in a column. */
    val toolExtent: Float,
    /** Quick ink in the shelf: how many colours, and whether the three widths fit too (docs/features/look-and-toolbar.md 1). */
    val quickColours: Int = 0,
    val quickWidths: Boolean = false,
) {
    companion object {
        /** A tool's width in a row: room for its name ("Highlighter"). */
        const val TOOL_WIDTH = 58f
        const val TOOL_HEIGHT = 56f
        /** A tool's height in a column that would otherwise lose a quick colour or width. */
        const val SNUG_HEIGHT = 52f

        /** A tool's height in a short column: a finger's target, or a mouse's. */
        fun shortHeight(finger: Boolean) = if (finger) 48f else 40f

        /** The shelf's height in a row. */
        const val ROW = 68f

        /** The shelf's width in a column: room for a tool's name. */
        const val COLUMN = 76f

        /** The space between the shelf and the window's edge. */
        const val MARGIN = 6f

        /** The disc of a button, on the top bar and in the shelf. */
        const val DISC = 40f

        private const val DIVIDER = 9f
        private const val PADDING = 12f + 2 * MARGIN
        private const val INK = 72f
        private const val CHIPS = 164f // page chip and zoom chip
        private const val TOP_BAR_ITEMS = 48f + 100f + 4 * 48f // back, title, find live pages more (Share is in More when the shelf shares the row)
        private const val TOP_BAR = 56f
        private const val TOP_BAR_NARROW = 108f

        /** Quick ink: a colour's or width's hit size, and how many widths there are. */
        fun quickCell(finger: Boolean) = if (finger) 44f else 34f
        const val QUICK_WIDTHS = 3
        /** Fewer colours than this are not worth the room: the ink dot opens them all. */
        private const val QUICK_MIN = 3

        /** What [n] colours and the widths take along the shelf. A mouse's column has two side by side. */
        fun quickLength(horizontal: Boolean, finger: Boolean, n: Int, widths: Boolean): Float {
            if (n == 0) return 0f
            val q = quickCell(finger)
            return if (horizontal) q * (n + if (widths) QUICK_WIDTHS else 0) + DIVIDER
            else if (finger) q * n + DIVIDER else q * ((n + 1) / 2 + if (widths) (QUICK_WIDTHS + 1) / 2 else 0) + DIVIDER
        }

        /** The most quick ink that fits in [room] more: colours and widths, then fewer, then none. */
        private fun quickFit(horizontal: Boolean, finger: Boolean, want: Int, room: Float): Pair<Int, Boolean> {
            if (want < QUICK_MIN) return 0 to false
            val widths = horizontal || !finger
            if (widths && quickLength(horizontal, finger, want, true) <= room) return want to true
            for (n in want downTo QUICK_MIN) if (quickLength(horizontal, finger, n, false) <= room) return n to false
            return 0 to false
        }

        /** Length of the shelf along its edge, its margins included. */
        fun length(horizontal: Boolean, cell: Float, tools: Int, toolExtent: Float, undo: Boolean, chips: Boolean): Float {
            val ink = if (horizontal) INK else cell + 12f
            var n = (if (undo) 2 * cell else 0f) + cell /* input */ + tools * toolExtent + 2 * cell /* insert, more */ + ink + 3 * DIVIDER + PADDING
            if (chips) n += CHIPS + cell + DIVIDER
            return n
        }

        fun of(widthDp: Float, heightDp: Float, edge: ShelfEdge, finger: Boolean, tools: Int, topExtra: Float = 0f, quick: Int = 0): DeskLayout {
            val cell = if (finger) 48f else 40f
            if (quick >= QUICK_MIN && edge.horizontal) {
                // Colours in reach come before the page and zoom chips, which go to the row under the page.
                val merged = edge == ShelfEdge.Top
                val bars = if (merged) TOP_BAR_ITEMS + topExtra else 0f
                for (top in if (merged) listOf(true, false) else listOf(false)) for (chips in listOf(true, false)) {
                    val room = widthDp - (if (top) bars else 0f) - length(true, cell, tools, TOOL_WIDTH, undo = true, chips = chips)
                    val (n, w) = quickFit(true, finger, quick, room)
                    // Chips stay only when all the colours still fit beside them.
                    if (n == quick || !chips && n > 0) return DeskLayout(edge, top, chips, undoRedoInShelf = true, cell, TOOL_WIDTH, n, w)
                }
            }
            if (edge == ShelfEdge.Top && widthDp >= TOP_BAR_ITEMS + topExtra + length(true, cell, tools, TOOL_WIDTH, undo = true, chips = true)) {
                return DeskLayout(edge, mergedTopBar = true, chipsInShelf = true, undoRedoInShelf = true, cell, TOOL_WIDTH)
            }
            if (edge.horizontal) {
                val chips = widthDp >= length(true, cell, tools, TOOL_WIDTH, undo = true, chips = true)
                val undo = widthDp >= length(true, cell, tools, TOOL_WIDTH, undo = true, chips = chips)
                return DeskLayout(edge, false, chips, undo, cell, TOOL_WIDTH)
            }
            val room = heightDp - if (widthDp < ShellLayout.NARROW_TOP_BAR_DP) TOP_BAR_NARROW else TOP_BAR
            val short = shortHeight(finger)
            fun fits(extent: Float, undo: Boolean) = room >= length(false, cell, tools, extent, undo, chips = false)
            val (extent, undo) = when {
                fits(TOOL_HEIGHT, true) -> TOOL_HEIGHT to true
                fits(short, true) -> short to true
                fits(TOOL_HEIGHT, false) -> TOOL_HEIGHT to false
                else -> short to false
            }
            fun left(e: Float) = room - length(false, cell, tools, e, undo, chips = false)
            // Slightly closer tools can make room for every colour and width.
            if (extent == TOOL_HEIGHT && quick >= QUICK_MIN && quickFit(false, finger, quick, left(extent)) != quick to !finger) {
                val (n, w) = quickFit(false, finger, quick, left(SNUG_HEIGHT))
                if (n == quick && (w || finger)) return DeskLayout(edge, false, chipsInShelf = false, undoRedoInShelf = undo, cell, SNUG_HEIGHT, n, w)
            }
            val (n, w) = quickFit(false, finger, quick, left(extent))
            return DeskLayout(edge, false, chipsInShelf = false, undoRedoInShelf = undo, cell, extent, n, w)
        }
    }
}

/** Where the Desk's controls are on screen (root pixels), so a tray or menu can be placed next to the one that opens it. */
internal class ShellAnchors {
    val rects = mutableStateMapOf<String, Rect>()
}

/** Records this control's bounds under [key]. */
@Composable
internal fun Modifier.anchor(anchors: ShellAnchors, key: String): Modifier {
    DisposableEffect(key) { onDispose { anchors.rects.remove(key) } }
    return onGloballyPositioned { g -> val r = g.boundsInRoot(); if (anchors.rects[key] != r) anchors.rects[key] = r }
}

/** Where a panel of [panelW] x [panelH] goes in an area, next to its anchor (area coordinates), and where its notch points. */
object AnchorPlacement {
    data class Spot(val x: Float, val y: Float, val notch: Float)

    /**
     * [edge] is the shelf's edge, so the panel sits on the anchor's page side. It is clamped [margin] inside the area;
     * [Spot.notch] is the position along the panel's shelf-facing side nearest the anchor's middle.
     */
    fun place(edge: ShelfEdge, anchor: Rect?, panelW: Float, panelH: Float, areaW: Float, areaH: Float, margin: Float): Spot {
        val maxX = (areaW - panelW - margin).coerceAtLeast(margin)
        val maxY = (areaH - panelH - margin).coerceAtLeast(margin)
        val c = anchor?.center ?: Offset(areaW / 2, areaH / 2)
        val x = when (edge) {
            ShelfEdge.Left -> (anchor?.right ?: 0f) + margin
            ShelfEdge.Right -> (anchor?.left ?: areaW) - margin - panelW
            else -> c.x - panelW / 2
        }.coerceIn(margin, maxX)
        val y = when (edge) {
            ShelfEdge.Top -> (anchor?.bottom ?: 0f) + margin
            ShelfEdge.Bottom -> (anchor?.top ?: areaH) - margin - panelH
            else -> c.y - panelH / 2
        }.coerceIn(margin, maxY)
        val along = if (edge.horizontal) c.x - x else c.y - y
        val len = if (edge.horizontal) panelW else panelH
        val inset = minOf(20f, len / 2)
        return Spot(x, y, along.coerceIn(inset, (len - inset).coerceAtLeast(inset)))
    }
}
