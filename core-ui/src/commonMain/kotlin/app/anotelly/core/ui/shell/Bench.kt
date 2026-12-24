package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** A window over the page for work that needs room: a table, a sum, a graph. [on] is the element being changed, or null for a new one. */
sealed interface Bench {
    data class Table(val on: Pair<String, PageElement>? = null) : Bench
    data class Maths(val text: String = "") : Bench
    class Scan(val job: ScanJob) : Bench
    data class Graph(val on: Pair<String, PageElement>? = null, val formulas: List<String> = emptyList()) : Bench
}

/** The frame every bench has: a title, one filled action, and all the room the window gives up to [wide]. */
@Composable
internal fun BenchFrame(
    title: String, onClose: () -> Unit, wide: Dp = 920.dp, tall: Dp = 760.dp,
    action: String? = null, onAction: () -> Unit = {}, enabled: Boolean = true,
    extra: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) = LayerDialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
    val c = Ds.colors
    Box(Modifier.fillMaxSize().padding(DsSpace.md).imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = wide).fillMaxWidth().heightIn(max = tall).fillMaxHeight().dsShadow(DsElevation.Sheet, DsShape.large)
                .background(c.surfaceRaised, DsShape.large).border(1.dp, c.outline, DsShape.large).semantics { paneTitle = Words.say(title) },
        ) {
            Row(Modifier.fillMaxWidth().padding(start = DsSpace.lg, end = DsSpace.sm, top = DsSpace.sm, bottom = DsSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                Text(title, style = DsType.title, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                extra()
                if (action != null) DsButton(action, onAction, kind = DsButtonKind.Primary, enabled = enabled)
                DsIconButton(DsIcon.Close, onClose, name = "Close $title", shortcut = "Esc")
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = DsSpace.lg), content = content)
        }
    }
}

@Composable
internal fun BenchHost(ctx: ShellContext) {
    val bench = ctx.shell.bench ?: return
    val close = { ctx.shell.bench = null }
    TrackOverlay(ctx.editor) { close() }
    when (bench) {
        is Bench.Table -> TableBench(ctx, bench, close)
        is Bench.Maths -> MathsBench(ctx, bench, close)
        is Bench.Graph -> GraphBench(ctx, bench, close)
        is Bench.Scan -> ScanBench(ctx, bench, close)
    }
}

/** Puts a new element of [w] x [h] in the middle of what is on screen, inside the page, and selects it. */
internal fun EditorState.placeNew(kind: ElementKind, w: Float, h: Float, make: (PageElement) -> PageElement): Boolean {
    val at = placement() ?: return false
    val page = state.page(at.id) ?: return false
    val k = minOf(1f, (page.width - 2 * EDGE) / w, (page.height - 2 * EDGE) / h)
    val e = make(PageElement(newId(), kind.id, 0f, 0f, w * k, h * k))
    val put = e.copy(x = (at.x - e.w / 2).coerceIn(EDGE, maxOf(EDGE, page.width - e.w - EDGE)), y = (at.y - e.h / 2).coerceIn(EDGE, maxOf(EDGE, page.height - e.h - EDGE)))
    perform(listOf(Operation.PutElement(at.id, put)))
    tools.tool = Tool.Lasso
    selection = Selection(at.id, emptySet(), setOf(put.id))
    return true
}

private const val EDGE = 24f
