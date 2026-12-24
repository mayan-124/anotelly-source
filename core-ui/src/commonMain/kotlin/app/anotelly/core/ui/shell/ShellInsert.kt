package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** What the bucket fills: "More options" of the Fill popover and of the More tools tray. */
@Composable
internal fun FillMoreOptions(t: ToolState) {
    val cfg = t.bucket
    DsToggleRow("Closed shapes", cfg.fillShapes, { t.bucket = t.bucket.copy(fillShapes = it) }, help = "Fill inside drawn shapes.", flush = true)
    DsToggleRow("Loops of ink", cfg.fillInk, { t.bucket = t.bucket.copy(fillInk = it) }, help = "Fill inside handwriting that closes a loop.", flush = true)
    DsToggleRow("Page edge closes an area", cfg.pageEdge, { t.bucket = t.bucket.copy(pageEdge = it) }, flush = true)
    Help("A wider gap setting closes bigger holes, but can also fill past thin gaps you meant to keep. The highlighter never stops the fill.")
}
