package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*
import kotlin.math.roundToInt

/** Lets a book be dragged to a folder: at once with a mouse, after holding it with a finger or pen (which also selects it), so scrolling stays as it is. */
@Composable
internal fun Modifier.dragsToFolder(app: AppState, nb: NotebookSummary): Modifier {
    val shelf = app.shelf; val at = remember { arrayOfNulls<LayoutCoordinates>(1) }; val title by rememberUpdatedState(nb.title)
    fun root(p: Offset) = at[0]?.takeIf { it.isAttached }?.localToRoot(p)
    DisposableEffect(nb.id) { onDispose { if (shelf.drag?.ids?.contains(nb.id) == true) shelf.endDrag(drop = false) } }
    return alpha(if (shelf.drag?.ids?.contains(nb.id) == true) .45f else 1f).onGloballyPositioned { at[0] = it }.pointerInput(nb.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Mouse) awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val first = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
            shelf.startDrag(nb.id, title, root(first.position) ?: return@awaitEachGesture)
            val done = drag(first.id) { c -> root(c.position)?.let(shelf::dragTo); c.consume() }
            shelf.endDrag(drop = done)
        }
    }
}

/** A place that takes books: [drop] gets them. It shows a frame while they are over it. */
@Composable
internal fun Modifier.takesBooks(app: AppState, key: String, drop: (Set<String>) -> Unit): Modifier {
    val shelf = app.shelf; val latest = rememberUpdatedState(drop); val c = Ds.colors
    DisposableEffect(key) { onDispose { shelf.places.remove(key) } }
    return (if (shelf.over == key) border(2.dp, c.marker, DsShape.small) else this).onGloballyPositioned { shelf.places[key] = ShelfState.Place(it.boundsInRoot()) { ids -> latest.value(ids) } }
}

/** What is being dragged, beside the pointer. */
@Composable
internal fun DragGhost(app: AppState) {
    val d = app.shelf.drag ?: return; val c = Ds.colors; val origin = remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin.value = it.boundsInRoot().topLeft }) {
        Row(
            Modifier.offset { val p = app.shelf.dragAt - origin.value; IntOffset((p.x + 14.dp.toPx()).roundToInt(), (p.y + 10.dp.toPx()).roundToInt()) }.dsShadow(DsElevation.Sheet, DsShape.small).background(c.surfaceRaised, DsShape.small).border(1.dp, c.outline, DsShape.small).padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) { DsIconImage(DsIcon.Folder, c.accent, Modifier.size(18.dp)); Verbatim(d.title, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, modifier = Modifier.widthIn(max = 220.dp)) }
    }
}
