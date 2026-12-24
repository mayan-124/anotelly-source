package app.anotelly.core.ui

/**
 * The `(page, width)` renders that failed, so a PDF background does not retry a page that threw
 * every frame (each retry costs a render attempt on the PDF thread). The canvas asks for a page
 * again on every redraw while nothing is cached; a remembered failure ends that loop. A page
 * asked for at another width is tried once at that width. Bounded: the oldest entries go first.
 * Safe to call from the render thread and the UI thread.
 */
class FailedRenders(private val limit: Int = 256) {
    private val keys = LinkedHashSet<Long>()

    private fun key(page: Int, width: Int) = (page.toLong() shl 32) or (width.toLong() and 0xFFFFFFFFL)

    fun hasFailed(page: Int, width: Int): Boolean = synchronized(keys) { key(page, width) in keys }

    fun record(page: Int, width: Int) = synchronized(keys) {
        val k = key(page, width)
        keys.remove(k)
        keys.add(k)
        while (keys.size > limit) keys.remove(keys.first())
    }

    fun clear() = synchronized(keys) { keys.clear() }
}
