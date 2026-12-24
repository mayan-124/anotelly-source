package app.anotelly.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The order to read pages in, as indexes: the pages on screen, the one in the middle first, then the
 * pages just after them (the way a notebook is read), alternating with those just before, [ahead] on each side.
 */
fun pageLoadOrder(first: Int, last: Int, pageCount: Int, ahead: Int = AHEAD_PAGES): List<Int> {
    if (pageCount <= 0 || first > last) return emptyList()
    val a = first.coerceIn(0, pageCount - 1)
    val b = last.coerceIn(a, pageCount - 1)
    val mid = (a + b) / 2
    val out = ArrayList<Int>()
    for (i in a..b) out += i
    out.sortWith(compareBy({ kotlin.math.abs(it - mid) }, { it }))
    for (k in 1..ahead) {
        if (b + k < pageCount) out += b + k
        if (a - k >= 0) out += a - k
    }
    return out
}

const val AHEAD_PAGES = 3

/**
 * Keeps the pages near the screen in memory: reads in the pages that scroll into view (and a few
 * ahead), nearest first, and lets go of the ones far away when the notebook is over its memory cap.
 * Put it next to the page canvas. A cancelled read (the view moved on) simply stops.
 */
@Composable
fun PageLoading(editor: EditorState) {
    LaunchedEffect(editor) {
        snapshotFlow {
            val r = editor.viewport.visiblePages()
            (r.first to r.last) to editor.viewport.layout
        }.distinctUntilChanged().collectLatest { (range, layout) ->
            val ids = layout.ids
            editor.loadPages(pageLoadOrder(range.first, range.second, ids.size).map { ids[it] })
        }
    }
}
