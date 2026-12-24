package app.anotelly.core.ui

import app.anotelly.core.ink.Eraser
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.Operation
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Keep the original circle samples, exact splitting and per-sample operations. Only skip strokes
 * the same radius-inflated bounds check in [Eraser.hits] would reject at every sample. The editor
 * supplies the filtered strokes in paint order again after a mutation, including newly cut pieces.
 */
internal fun partialEraseAlong(
    pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float,
    targets: () -> List<Stroke>, apply: (List<Operation>) -> Boolean,
) {
    val dx = x1 - x0
    val dy = y1 - y0
    val len = sqrt(dx * dx + dy * dy)
    val n = max(1, ceil(len / max(radius / 2f, 0.01f)).toInt())
    val endX = x0 + dx
    val endY = y0 + dy
    // Use the actual computed endpoints: at extreme offsets x0 + (x1 - x0) can differ from x1.
    // Finite multiply/add is monotone for t in [0,1]; any suspect transform uses the old scan.
    val sweep = if (radius.isFinite() && radius >= 0f && len.isFinite() &&
        x0.isFinite() && y0.isFinite() && endX.isFinite() && endY.isFinite()) {
        Rect(minOf(x0, endX), minOf(y0, endY), maxOf(x0, endX), maxOf(y0, endY))
    } else null
    var retained: List<Stroke>? = null
    for (k in 0..n) {
        val current = if (sweep == null) targets() else retained ?: targets().filter { stroke ->
            val b = stroke.bounds().inflate(radius)
            val safe = b.left.isFinite() && b.top.isFinite() && b.right.isFinite() && b.bottom.isFinite() &&
                b.left <= b.right && b.top <= b.bottom
            !safe || b.intersects(sweep)
        }.also { retained = it }
        if (sweep != null && current.isEmpty()) break
        val t = k / n.toFloat()
        val x = x0 + dx * t
        val y = y0 + dy * t
        val ops = ArrayList<Operation>()
        for (stroke in current) {
            val pieces = Eraser.splitAt(stroke, x, y, radius) ?: continue
            ops += Operation.EraseStroke(pageId, stroke.id)
            pieces.forEach { ops += Operation.AddStroke(pageId, it) }
        }
        if (ops.isNotEmpty() && apply(ops)) retained = null
    }
}
