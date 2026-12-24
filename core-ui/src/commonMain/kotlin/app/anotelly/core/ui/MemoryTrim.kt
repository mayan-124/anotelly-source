package app.anotelly.core.ui

import app.anotelly.core.ink.stamp.StampMemory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * What to free, and in which order, when the device says memory is short (Android's low-memory notices) or
 * the heap stays nearly full after collections (Windows, see [pressureFor]). Only things that can be made
 * again are freed, **never the notebook itself** (its pages, strokes, log): first the stamp-stroke images
 * and dabs (cheap to redraw), then the settled-page pictures (one full draw of each page in view), then the drawn PDF pages.
 * [trim] is for the screen thread only.
 */
object MemoryTrim {
    /** Freed first to last. */
    enum class Layer { StampImages, SettledPages, PdfPages }

    private class Entry(val layer: Layer, val free: (StampMemory.Pressure) -> Unit)

    /** Caches come and go on other threads too (a PDF is opened in the background). */
    private val entries = MutableStateFlow<List<Entry>>(emptyList())

    /** Adds a cache to free at [layer]; call the returned function when the cache is closed. */
    fun register(layer: Layer, free: (StampMemory.Pressure) -> Unit): () -> Unit {
        val e = Entry(layer, free)
        entries.update { it + e }
        return { entries.update { it - e } }
    }

    /** Frees every registered cache for [level], layer by layer in [Layer] order. */
    fun trim(level: StampMemory.Pressure) {
        if (level == StampMemory.Pressure.None) return
        for (layer in Layer.entries) for (e in entries.value) if (e.layer == layer) e.free(level)
    }

    val registered: Int get() = entries.value.size

    /**
     * How short of memory a heap with [usedAfterGc] bytes live after the last collection, of [max] bytes, is:
     * above 85 % moderate, above 93 % critical.
     */
    fun pressureFor(usedAfterGc: Long, max: Long): StampMemory.Pressure {
        if (max <= 0) return StampMemory.Pressure.None
        val f = usedAfterGc.toDouble() / max
        return when {
            f > 0.93 -> StampMemory.Pressure.Critical
            f > 0.85 -> StampMemory.Pressure.Moderate
            else -> StampMemory.Pressure.None
        }
    }
}

/** The app is not being used (minimised, or in the background): everything that can be made again goes, the handwriting reader too. */
fun AppState.restMemory() { reader.rest(); MemoryTrim.trim(StampMemory.Pressure.Critical) }
