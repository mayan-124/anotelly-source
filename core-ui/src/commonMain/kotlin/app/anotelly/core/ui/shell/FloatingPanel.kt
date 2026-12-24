package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.roundToInt

/** Where a panel over the page is and how large; it stays while the notebook is open. */
@Stable
class PanelPlace(w: Float, h: Float) {
    var w by mutableStateOf(w); var h by mutableStateOf(h); var x by mutableStateOf(16f); var y by mutableStateOf(16f); var full by mutableStateOf(false)
}

/**
 * A window over the page: moved by its bar, resized at its corner, made full; the page stays writable around it. On a narrow screen it is always
 * full. [free]: what must stay free at the right edge (the AI helper).
 */
@Composable
internal fun BoxScope.FloatingPanel(ctx: ShellContext, id: String, name: String, place: PanelPlace, free: Dp = 0.dp, bar: @Composable RowScope.(small: Boolean) -> Unit, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Ds.colors
    BoxWithConstraints(Modifier.matchParentSize()) {
        val d = LocalDensity.current; val right = if (maxWidth > 900.dp) free else 0.dp; val rw = with(d) { (maxWidth - right).toPx() }; val rh = with(d) { maxHeight.toPx() }; val small = maxWidth < 560.dp; val wide = place.full && right == 0.dp || small; val top = ctx.editor.viewport.topCover
        val pw = with(d) { place.w.dp.toPx() }.coerceAtMost(rw - 16f); val ph = with(d) { place.h.dp.toPx() }.coerceAtMost(rh - top - 16f)
        val px = place.x.coerceIn(0f, (rw - pw).coerceAtLeast(0f)); val py = place.y.coerceIn(top, (rh - ph).coerceAtLeast(top)); val shape = RoundedCornerShape(if (wide) 0.dp else 18.dp)
        val move = rememberUpdatedState { bx: Float, by: Float -> place.x = (px + bx).coerceIn(0f, (rw - pw).coerceAtLeast(0f)); place.y = (py + by).coerceIn(top, (rh - ph).coerceAtLeast(top)) }
        Column(
            (if (wide) Modifier.fillMaxSize().padding(top = with(d) { top.toDp() }) else Modifier.offset { IntOffset(px.roundToInt(), py.roundToInt()) }.size(with(d) { pw.toDp() }, with(d) { ph.toDp() }))
                .blocksPen(ctx.editor, id).dsShadow(DsElevation.Sheet, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).clip(shape).semantics { paneTitle = name }.pointerInput(Unit) { detectDragGestures { _, _ -> } },
        ) {
            Row(Modifier.fillMaxWidth().pointerInput(wide) { if (!wide) detectDragGestures { ch, by -> ch.consume(); move.value(by.x, by.y) } }.padding(DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                bar(small)
                if (!small && right == 0.dp) DsIconButton(if (place.full) DsIcon.ChevronDown else DsIcon.Expand, { place.full = !place.full }, name = if (place.full) "Small window" else "Full size")
                DsIconButton(DsIcon.Close, close, name = "Close ${name.replaceFirstChar { if (it.isDigit()) it else it.lowercaseChar() }}")
            }
            content()
            if (!wide) Box(Modifier.align(Alignment.End).size(26.dp).pointerInput(Unit) { detectDragGestures { ch, by -> ch.consume(); place.w = (place.w + by.x / density).coerceIn(440f, 1800f); place.h = (place.h + by.y / density).coerceIn(300f, 1300f) } }, contentAlignment = Alignment.Center) { DsIconImage(DsIcon.Resize, c.onSurfaceMuted, Modifier.size(16.dp)) }
        }
    }
}
