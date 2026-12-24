package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class ShelfView(val label: String) { Grid("Covers"), List("List") }

/** Smallest width of a book's cell; the grid shares out what is left. */
internal enum class CoverSize(val label: String, val cell: Int) { Small("Small", 116), Medium("Medium", 160), Large("Large", 230) }

/** What a key pressed in the library asks for (Windows; docs/features/home-shelf.md 10). */
enum class ShelfKey { New, QuickNote, Search, SelectAll, Delete, Escape }

/** How the shelf looks and what is selected on it. The look is saved on this device; the selection is not. */
@Stable
class ShelfState(private val app: AppState) {
    internal var sort by mutableStateOf(ShelfSort.Default)
        private set
    internal var names by mutableStateOf(false)
        private set
    internal var view by mutableStateOf(ShelfView.Grid)
        private set
    internal var size by mutableStateOf(CoverSize.Medium)
        private set
    internal var today by mutableStateOf(true)
        private set
    internal var streak by mutableStateOf(true)
        private set

    var selecting by mutableStateOf(false)
        private set
    var selected by mutableStateOf(emptySet<String>())
        private set

    /** Notebooks being dragged to a folder, where the pointer is (in the window), and the places that take them. */
    internal class Drag(val ids: Set<String>, val title: String)
    internal var drag by mutableStateOf<Drag?>(null)
        private set
    internal var dragAt by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
        private set
    internal class Place(val bounds: androidx.compose.ui.geometry.Rect, val drop: (Set<String>) -> Unit)
    internal val places = androidx.compose.runtime.mutableStateMapOf<String, Place>()
    /** The place under the pointer. The last one drawn wins, as on the screen. */
    internal val over: String? get() = if (drag == null) null else places.entries.lastOrNull { it.value.bounds.contains(dragAt) }?.key

    /** Takes [id] along, with all selected ones when it is one of them. */
    internal fun startDrag(id: String, title: String, at: androidx.compose.ui.geometry.Offset) { val ids = if (selecting && id in selected) selected else setOf(id); drag = Drag(ids, if (ids.size == 1) title else "${ids.size} notebooks"); dragAt = at }
    internal fun dragTo(at: androidx.compose.ui.geometry.Offset) { dragAt = at }
    internal fun endDrag(drop: Boolean) { val d = drag ?: return; val p = over?.let(places::get); drag = null; if (drop && p != null) { p.drop(d.ids); if (selecting) stopSelecting() } }

    /** Dialogs open over the library: keys belong to them. */
    internal var dialogs = 0
    /** Set by the library while it is on screen. */
    internal var onKey: ((ShelfKey) -> Boolean)? = null

    internal suspend fun load() {
        val v = app.onStore { listOf(SORT, NAMES, VIEW, SIZE, TODAY, STREAK).associateWith { getSetting(it) } }
        sort = ShelfSort.entries.find { it.name == v[SORT] } ?: ShelfSort.Default
        names = v[NAMES] == "true"
        view = ShelfView.entries.find { it.name == v[VIEW] } ?: ShelfView.Grid
        size = CoverSize.entries.find { it.name == v[SIZE] } ?: CoverSize.Medium
        today = v[TODAY] != "false"
        streak = v[STREAK] != "false"
    }

    internal fun updateSort(v: ShelfSort) { sort = v; app.settings.saveRaw(SORT, v.name) }
    internal fun updateNames(v: Boolean) { names = v; app.settings.saveRaw(NAMES, v.toString()) }
    internal fun updateView(v: ShelfView) { view = v; app.settings.saveRaw(VIEW, v.name) }
    internal fun updateSize(v: CoverSize) { size = v; app.settings.saveRaw(SIZE, v.name) }
    internal fun updateToday(v: Boolean) { today = v; app.settings.saveRaw(TODAY, v.toString()) }
    internal fun updateStreak(v: Boolean) { streak = v; app.settings.saveRaw(STREAK, v.toString()) }

    fun startSelecting(id: String? = null) { selecting = true; selected = setOfNotNull(id) }
    fun stopSelecting() { selecting = false; selected = emptySet() }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun select(ids: Collection<String>) { selecting = true; selected = ids.toSet() }
    /** Forgets selected notebooks that are no longer shown (deleted, moved away, filtered out). */
    internal fun keep(shown: Set<String>) { if (selected.any { it !in shown }) selected = selected.filterTo(HashSet()) { it in shown } }

    /** A shortcut in the library. False when it does nothing now, so the key goes on to whoever else wants it. */
    fun key(k: ShelfKey): Boolean = dialogs == 0 && app.screen == Screen.Library && !app.busy && onKey?.invoke(k) == true

    private companion object {
        const val SORT = "shelf.sort"
        const val NAMES = "shelf.names"
        const val VIEW = "shelf.view"
        const val SIZE = "shelf.size"
        const val TODAY = "shelf.today"
        const val STREAK = "shelf.streak"
    }
}
