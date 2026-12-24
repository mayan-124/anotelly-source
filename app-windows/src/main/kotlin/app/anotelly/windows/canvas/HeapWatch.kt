package app.anotelly.windows.canvas

import app.anotelly.core.ui.MemoryTrim
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType

/**
 * Windows has no low-memory notice, so the heap is watched instead: about once a second the memory still
 * live after the last collection of each heap pool is added up, and when it is nearly the whole heap the
 * caches that can be made again are freed ([MemoryTrim]). Live-after-collection, not "used", so garbage that
 * simply has not been collected yet never causes a trim. Screen thread only.
 */
object HeapWatch {
    private const val EVERY_FRAMES = 60
    private var frames = 0

    fun frame() {
        if (++frames < EVERY_FRAMES) return
        frames = 0
        val live = liveAfterCollection()
        MemoryTrim.trim(MemoryTrim.pressureFor(live, Runtime.getRuntime().maxMemory()))
    }

    internal fun liveAfterCollection(): Long =
        ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }.sumOf { it.collectionUsage?.used ?: 0L }
}
