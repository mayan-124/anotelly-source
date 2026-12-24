package app.anotelly.core.model

import app.anotelly.core.model.oplog.Operation

/**
 * Handwriting as a heading of the outline (docs/features/links-and-outline.md): an element that is never drawn, with the words
 * in [PageElement.text], the level in [PageElement.heading] and its ink in [PageElement.strokeIds]. Older apps keep it unseen.
 */
object InkHeadings {
    fun of(ink: List<Stroke>, title: String, level: Int, id: String = newId()): PageElement? {
        val b = bounds(ink) ?: return null
        return PageElement(id, ElementKind.InkHeading.id, b.left, b.top, b.width, b.height, text = title.replace('\n', ' ').trim().take(120), heading = level.coerceIn(1, 3), strokeIds = ink.map { it.id })
    }

    private fun bounds(ink: List<Stroke>): Rect? = ink.map { it.bounds() }.reduceOrNull { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }

    /** Whether some of its ink is still there. A page that is not in memory is believed. */
    fun isAlive(state: NotebookState, pageId: String, e: PageElement): Boolean {
        if (!state.isLoaded(pageId)) return true
        val ids = e.strokeIds?.toHashSet() ?: return false
        return state.strokes(pageId).any { it.id in ids }
    }

    /**
     * What has to be added to [ops] so headings stay with their ink. Moving, turning and recolouring replace strokes by new ones;
     * the eraser replaces one by its pieces. Without this the heading would be lost.
     */
    fun follow(state: NotebookState, ops: List<Operation>): List<Operation> {
        val gone = LinkedHashMap<String, HashSet<String>>()
        for (o in ops) if (o is Operation.EraseStroke) gone.getOrPut(o.pageId) { HashSet() } += o.strokeId
        if (gone.keys.none { p -> state.elements(p).any { it.type == ElementKind.InkHeading } }) return emptyList()
        // Headings the step itself puts somewhere (a page that is resized, ink sent to another page).
        val put = ops.filterIsInstance<Operation.PutElement>().map { it.element }.filter { it.type == ElementKind.InkHeading }
        val placed = put.mapTo(HashSet()) { it.id }; val taken = put.flatMapTo(HashSet()) { it.strokeIds.orEmpty() }
        val removed = ops.filterIsInstance<Operation.RemoveElement>().mapTo(HashSet()) { it.elementId }
        val added = ops.filterIsInstance<Operation.AddStroke>()
        val out = ArrayList<Operation>()
        for ((page, ids) in gone) {
            val headings = state.elements(page).filter { h -> h.type == ElementKind.InkHeading && h.id !in placed && h.id !in removed && h.strokeIds.orEmpty().any { it in ids } }
            if (headings.isEmpty()) continue
            val ink = state.strokes(page).associateBy { it.id }
            // One old stroke, one new one with as many points from the same moment; what is left over is looked for by place.
            val used = HashSet<String>(); val heirs = HashMap<String, List<Operation.AddStroke>>()
            for (id in ids) { val old = ink[id] ?: continue; added.firstOrNull { it.stroke.id !in used && it.stroke.points.size == old.points.size && it.stroke.startMs == old.startMs }?.let { used += it.stroke.id; heirs[id] = listOf(it) } }
            for (id in ids) if (id !in heirs) { val b = ink[id]?.bounds()?.inflate(1f) ?: continue; heirs[id] = added.filter { a -> a.pageId == page && a.stroke.id !in used && a.stroke.bounds().let { it.left >= b.left && it.top >= b.top && it.right <= b.right && it.bottom <= b.bottom } } }
            for (h in headings) {
                val now = h.strokeIds.orEmpty().flatMap { id -> if (id in ids) heirs[id].orEmpty().map { it.pageId to it.stroke } else listOfNotNull(ink[id]?.let { page to it }) }
                // All erased, or copied over by the step: the heading goes too, and comes back with Undo.
                val target = now.groupingBy { it.first }.eachCount().maxByOrNull { it.value }?.key
                if (target == null || now.any { it.second.id in taken }) { out += Operation.RemoveElement(page, h.id); continue }
                val next = of(now.filter { it.first == target }.map { it.second }, h.text.orEmpty(), h.heading ?: 2, h.id) ?: continue
                if (target != page) out += Operation.RemoveElement(page, h.id)
                out += Operation.PutElement(target, next)
            }
        }
        return out
    }
}
