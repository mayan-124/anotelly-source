package app.anotelly.core.ui.shell

import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.ShelfTools
import app.anotelly.core.ui.design.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dragging a tool to another place in the bar, or out of it (docs/features/look-and-toolbar.md). The mouse drags at once, a finger
 * or pen after holding. Nothing in the bar is rebuilt while dragging: the others only step aside, and letting go settles it.
 */
internal class ShelfDrag {
    var id by mutableStateOf<String?>(null); private set
    /** Where the pointer is, in the window. */
    var at by mutableStateOf(Offset.Zero); private set
    /** The tools it can stand among, in their order, and where each stood when the drag began. */
    private var group: List<String> = emptyList()
    private var slots: List<Rect> = emptyList()
    var target by mutableStateOf(-1); private set
    /** Far enough from the bar that letting go takes the tool out. */
    var out by mutableStateOf(false); private set
    private var reach = 0f

    fun start(id: String, group: List<String>, places: Map<String, Rect>, p: Offset, reach: Float) {
        val here = group.filter { it in places }; if (id !in here) return
        this.group = here; slots = here.map(places::getValue); this.reach = reach; this.id = id; move(p)
    }
    fun move(p: Offset) {
        if (id == null) return
        at = p; target = slots.indices.minBy { (slots[it].center - p).getDistanceSquared() }
        val l = slots.minOf { it.left }; val r = slots.maxOf { it.right }; val t = slots.minOf { it.top }; val b = slots.maxOf { it.bottom }
        out = id != "pen" && maxOf(l - p.x, p.x - r, t - p.y, p.y - b) > reach
    }
    /** How far tool [other] steps aside, in pixels. */
    fun shift(other: String): Offset {
        val mine = id ?: return Offset.Zero; val i = group.indexOf(other); val from = group.indexOf(mine); if (i < 0 || other == mine) return Offset.Zero
        val to = if (out) group.lastIndex else target
        val k = when { from < to && i in from + 1..to -> i - 1; from > to && i in to until from -> i + 1; else -> i }
        return if (k == i) Offset.Zero else slots[k].topLeft - slots[i].topLeft
    }
    /** The new order of [all] after letting go, or null when nothing changed. */
    fun end(all: List<String>, drop: Boolean): List<String>? {
        val mine = id; val gone = out; val to = target; id = null; out = false
        if (mine == null || !drop) return null
        if (gone) return all - mine
        return reorder(all, group, mine, to).takeIf { it != all }
    }

    companion object {
        /** [all] with [id] at place [to] among the tools of [group]; tools of other groups keep their places. */
        fun reorder(all: List<String>, group: List<String>, id: String, to: Int): List<String> {
            val next = group.toMutableList().also { it.remove(id); it.add(to.coerceIn(0, it.size), id) }.iterator()
            return all.map { if (it in group) next.next() else it }
        }
    }
}

/** Lets tool [id] be dragged among [group]. */
@Composable
internal fun Modifier.movesInShelf(ctx: ShellContext, id: String, group: List<String>): Modifier {
    if (id == ShellItems.CONTEXT_SLOT) return this
    val d = ctx.shell.shelfDrag; val settings = ctx.app.settings; val at = remember { arrayOfNulls<LayoutCoordinates>(1) }; val reach = with(LocalDensity.current) { 56.dp.toPx() }
    fun root(p: Offset) = at[0]?.takeIf { it.isAttached }?.localToRoot(p)
    DisposableEffect(id) { onDispose { if (d.id == id) d.end(emptyList(), drop = false) } }
    val aside by animateOffsetAsState(d.shift(id), if (d.id == null) snap() else DsMotion.spec(DsMotion.FAST_MS))
    return offset { IntOffset(aside.x.roundToInt(), aside.y.roundToInt()) }.alpha(if (d.id == id) .3f else 1f).onGloballyPositioned { at[0] = it }.pointerInput(id, group) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Mouse) awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val first = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
            // Holding has opened the tool's tray: moving on means it is to be moved.
            ctx.shell.closeMenus(); ctx.shell.popover = null
            d.start(id, group, ctx.shell.anchors.rects, root(first.position) ?: return@awaitEachGesture, reach)
            val done = drag(first.id) { c -> root(c.position)?.let(d::move); c.consume() }
            val was = settings.shelfTools; val removed = d.out
            d.end(was, done)?.let { next ->
                settings.updateShelfTools(next)
                if (removed) ctx.app.offer("${toolLabel(id)} was taken out of the toolbar.", "Undo") { settings.updateShelfTools(was) }
            }
        }
    }
}

/** The tool under the pointer while it is dragged; away from the bar it says what letting go does. */
@Composable
internal fun ShelfDragGhost(ctx: ShellContext) {
    val d = ctx.shell.shelfDrag; val id = d.id ?: return; val c = Ds.colors; var origin by remember { mutableStateOf(Offset.Zero) }; val half = with(LocalDensity.current) { 32.dp.toPx() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
        Column(Modifier.offset { val p = d.at - origin; IntOffset((p.x - half).roundToInt(), (p.y - half).roundToInt()) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).dsShadow(DsElevation.Sheet, DsShape.full).background(c.surfaceRaised, DsShape.full).border(2.dp, if (d.out) c.danger else c.accent, DsShape.full), Alignment.Center) {
                val ink = Color(shelfInk(ctx.editor.tools, id)).copy(alpha = 1f); Canvas(Modifier.size(44.dp)) { drawToolArt(id, ink, Color.Transparent) }
            }
            if (d.out) Box(Modifier.padding(top = 6.dp).background(c.danger, DsShape.full).padding(horizontal = 10.dp, vertical = 4.dp)) { Text("Take out", style = DsType.caption, color = c.surface) }
        }
    }
}

/** The pen type of a pen that stands in the bar on its own ("pen:marker"), or null. */
internal fun shelfPen(id: String): String? = id.takeIf { it.startsWith(ShelfTools.PEN) }?.removePrefix(ShelfTools.PEN)

/** Whether tool [id] of [tools] is the one in hand: a pen that stands there on its own takes that from the general Pen. */
internal fun inHand(t: app.anotelly.core.ui.ToolState, id: String, tools: List<String>): Boolean = t.tool in toolsOf(id) && when {
    shelfPen(id) != null -> t.penBrushId == shelfPen(id)
    id == "pen" -> tools.none { shelfPen(it) == t.penBrushId }
    else -> true
}

/** The ink shown on tool [id]. */
internal fun shelfInk(t: app.anotelly.core.ui.ToolState, id: String): Int = when {
    shelfPen(id) != null -> t.config(shelfPen(id)!!).color
    id == "pen" -> t.penConfig.color
    id == "highlighter" -> t.highlighterConfig.color
    else -> (if (writingTool(t) == app.anotelly.core.ui.Tool.Highlighter) t.highlighterConfig else t.penConfig).color
}
