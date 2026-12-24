package app.anotelly.core.model

/** How a selection moves in a drawing order (selection batch). */
enum class ArrangeOp(val label: String) {
    ToFront("Bring to front"), Forward("Bring forward"), Backward("Send backward"), ToBack("Send to back")
}

/**
 * [items] after moving the ones [selected] picks, keeping their order among themselves.
 * Forward and Backward pass over the nearest unselected neighbour of each block of selected items,
 * one step, so doing them again keeps going. Nothing else changes place.
 */
fun <T> arranged(items: List<T>, op: ArrangeOp, selected: (T) -> Boolean): List<T> {
    if (items.none(selected)) return items
    return when (op) {
        ArrangeOp.ToFront -> items.filterNot(selected) + items.filter(selected)
        ArrangeOp.ToBack -> items.filter(selected) + items.filterNot(selected)
        ArrangeOp.Forward -> {
            val out = items.toMutableList()
            // Walk from the top: a selected item swaps with the unselected one just above it.
            var i = out.size - 2
            while (i >= 0) {
                if (selected(out[i]) && !selected(out[i + 1])) { val t = out[i]; out[i] = out[i + 1]; out[i + 1] = t }
                i--
            }
            out
        }
        ArrangeOp.Backward -> {
            val out = items.toMutableList()
            var i = 1
            while (i < out.size) {
                if (selected(out[i]) && !selected(out[i - 1])) { val t = out[i]; out[i] = out[i - 1]; out[i - 1] = t }
                i++
            }
            out
        }
    }
}
