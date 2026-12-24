package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/*
 * The Desk's first-run tips, Focus and laser chrome and the docked side panel (docs/features/desk-shell.md 15).
 * Nothing here touches pen or canvas input.
 */

/** Ctrl and other key hints in the shelf's tooltips: only with a mouse (Windows). */
internal val LocalDeskTips = staticCompositionLocalOf { false }

// ---- First-run tips ----

/** Where a tip's note goes: on [TipSide] of its target, else the nearest free place in the window. Pure, so it is tested. */
internal object TipPlacement {
    enum class Side { Above, Below, Left, Right }

    fun sideFor(edge: ShelfEdge): Side = when (edge) {
        ShelfEdge.Top -> Side.Below
        ShelfEdge.Bottom -> Side.Above
        ShelfEdge.Left -> Side.Right
        ShelfEdge.Right -> Side.Left
    }

    fun place(target: Rect, side: Side, w: Float, h: Float, areaW: Float, areaH: Float, gap: Float, margin: Float, blocked: List<Rect>): Rect {
        fun x(v: Float) = v.coerceIn(margin, (areaW - w - margin).coerceAtLeast(margin))
        fun y(v: Float) = v.coerceIn(margin, (areaH - h - margin).coerceAtLeast(margin))
        val cx = target.center.x - w / 2
        val cy = target.center.y - h / 2
        val baseX = x(when (side) { Side.Above, Side.Below -> cx; Side.Left -> target.left - gap - w; Side.Right -> target.right + gap })
        val baseY = y(when (side) { Side.Left, Side.Right -> cy; Side.Above -> target.top - gap - h; Side.Below -> target.bottom + gap })
        val xs = listOf(baseX) + blocked.flatMap { listOf(x(it.left - w - margin), x(it.right + margin)) }
        val ys = listOf(baseY) + blocked.flatMap { listOf(y(it.top - h - margin), y(it.bottom + margin)) }
        var best: Rect? = null
        var bestD = Float.MAX_VALUE
        for (px in xs) for (py in ys) {
            val r = Rect(px, py, px + w, py + h)
            if (blocked.any { it.overlaps(r) }) continue
            val d = (px - baseX) * (px - baseX) + (py - baseY) * (py - baseY)
            if (d < bestD) { bestD = d; best = r }
        }
        return best ?: Rect(baseX, baseY, baseX + w, baseY + h)
    }
}

/** Opens the tips the first time a notebook is shown in the Desk on this device. */
@Composable
internal fun TipsOnce(ctx: ShellContext) {
    LaunchedEffect(ctx.editor) {
        if (!ctx.app.settings.deskTipsSeen) ctx.shell.tipsOpen = true
    }
}

// In the order they are placed: each later note moves round the ones before it.
private val TIPS = listOf(
    "undo" to (2 to "Hold Undo to open History."),
    "pen" to (1 to "Tap the pen in your hand to open its options. Tap it again to close them."),
    "more" to (3 to "Pages, study, history and settings are in More."),
)

private val ANDROID_TIPS = TIPS.map { (key, tip) -> key to when (key) {
    "more" -> 3 to "Settings and every other tool are in More."
    "pen" -> 1 to "Write with a finger or pen. Two fingers move the page. Tap Pen again for its options."
    else -> tip
} }

/**
 * The dimmed screen with three notes pointing at the real controls, wherever the shelf is. Skip, a tap or Esc closes
 * it for good on this device; while it is up it counts as a layer, so nothing under it can be drawn on.
 */
@Composable
internal fun BoxScope.FirstRunTips(ctx: ShellContext, desk: DeskLayout) {
    val close = { ctx.shell.tipsOpen = false; ctx.app.settings.markDeskTipsSeen() }
    TrackOverlay(ctx.editor, close)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var notes by remember { mutableStateOf(emptyList<Pair<Rect, Rect>>()) } // note to its target
    val simple = LocalAndroidUi.current && ctx.app.settings.simpleBar
    val targets = (if (simple) ANDROID_TIPS else TIPS).mapNotNull { (key, tip) -> ctx.shell.anchors.rects[key]?.let { Triple(key, it.translate(-origin.x, -origin.y), tip) } }
    val c = Ds.colors
    Layout(
        modifier = Modifier.matchParentSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(Unit) { detectTapGestures { close() } }
            .drawBehind {
                // Dimmed all but the three controls.
                val dim = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    for ((_, r, _) in targets) addRoundRect(RoundRect(r, CornerRadius(12.dp.toPx())))
                }
                drawPath(dim, Color(0x8C1F2328))
                // In dark mode the controls are as dark as the dimming: a light ring marks them.
                if (c.dark) for ((_, r, _) in targets) drawRoundRect(DeskOnOverlay, r.topLeft, r.size, CornerRadius(12.dp.toPx()), style = Stroke(2.dp.toPx()))
                for ((note, target) in notes) {
                    val from = Offset(target.center.x.coerceIn(note.left + 20.dp.toPx(), (note.right - 20.dp.toPx()).coerceAtLeast(note.left + 20.dp.toPx())), target.center.y.coerceIn(note.top + 16.dp.toPx(), (note.bottom - 16.dp.toPx()).coerceAtLeast(note.top + 16.dp.toPx())))
                    val to = Offset(from.x.coerceIn(target.left, target.right), from.y.coerceIn(target.top, target.bottom))
                    drawLine(DeskOnOverlay, from, to, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(DeskOnOverlay, 5.dp.toPx(), to)
                }
            }
            .semantics { paneTitle = Words.say("Quick tour") },
        content = {
            for ((_, _, tip) in targets) TipNote(tip.first, tip.second)
            TipsPill(close)
        },
    ) { measurables, cons ->
        val w = cons.maxWidth.toFloat()
        val h = cons.maxHeight.toFloat()
        val margin = 8.dp.toPx()
        val gap = 18.dp.toPx()
        val placed = measurables.mapIndexed { i, m ->
            val max = if (i < targets.size) (if (targets[i].first == "undo") 210.dp else 280.dp) else 280.dp
            m.measure(Constraints(maxWidth = minOf(max.roundToPx(), cons.maxWidth - 2 * margin.toInt())))
        }
        val blocked = targets.mapTo(ArrayList()) { it.second }
        val spots = ArrayList<Rect>()
        for ((i, p) in placed.withIndex()) {
            val spot = if (i < targets.size) {
                val (key, target, _) = targets[i]
                // Android's bars: Undo and More are above the page, the tools at its foot or above it.
                val side = if (simple) { if (ctx.shell.toolsAtFoot && key != "more" && key != "undo") TipPlacement.Side.Above else TipPlacement.Side.Below }
                else if (key == "more" && ctx.app.settings.floatingBar && ctx.shell.toolsAtFoot) TipPlacement.Side.Above else if (key == "more" || (key == "undo" && !desk.undoRedoInShelf)) TipPlacement.Side.Below else TipPlacement.sideFor(desk.edge)
                TipPlacement.place(target, side, p.width.toFloat(), p.height.toFloat(), w, h, gap, margin, blocked)
            } else TipPlacement.place(Rect(Offset(w / 2, h / 2), 0f), TipPlacement.Side.Below, p.width.toFloat(), p.height.toFloat(), w, h, -p.height / 2f, margin, blocked)
            blocked += spot
            spots += spot
        }
        val lines = targets.indices.map { spots[it] to targets[it].second }
        if (lines != notes) notes = lines
        layout(cons.maxWidth, cons.maxHeight) { for ((i, p) in placed.withIndex()) p.place(spots[i].left.toInt(), spots[i].top.toInt()) }
    }
}

@Composable
private fun TipNote(number: Int, text: String) {
    val c = Ds.colors
    Row(
        Modifier.deskCard(RoundedCornerShape(16.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(24.dp).background(c.accent, DsShape.full), contentAlignment = Alignment.Center) { Text("$number", style = DsType.bodyStrong, color = c.onAccent) }
        Text(text, style = DsType.body, color = c.onSurface)
    }
}

@Composable
private fun TipsPill(onSkip: () -> Unit) {
    val c = Ds.colors
    Row(
        Modifier.deskCard(RoundedCornerShape(24.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Quick tour, 3 tips", style = DsType.body, color = c.onSurface)
        DsButton("Skip", onSkip, shortcut = null)
    }
}

// ---- Focus mode and laser ----

/** Focus mode's one control: a round dark button at the foot, with the study timer beside it while it runs. */
@Composable
internal fun BoxScope.DeskFocusExit(layout: ShellLayout, ctx: ShellContext) {
    val f = ctx.app.focus
    @Suppress("UNUSED_EXPRESSION") f.now
    Row(
        Modifier.align(if (layout.mirrored) Alignment.BottomStart else Alignment.BottomEnd)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout)).padding(DsSpace.md)
            .blocksPen(ctx.editor, "focusHandle"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        if (f.active) Text(
            PomodoroTimer.format(f.remaining), style = DsType.body, color = DeskOnOverlay,
            modifier = Modifier.background(DeskOverlay, DsShape.full).padding(horizontal = DsSpace.md, vertical = DsSpace.sm),
        )
        // On the night desk the usual overlay disc all but disappears: a lighter one with an edge there.
        val night = Ds.colors.dark
        CompositionLocalProvider(LocalDsColors provides deskTokens(night).shelf.colors) {
            Box(Modifier.size(DsSize.touch), contentAlignment = Alignment.Center) {
                val disc = if (night) Modifier.background(deskTokens(false).shelf.button, DsShape.full).border(1.5.dp, Ds.colors.outlineStrong, DsShape.full)
                else Modifier.background(DeskOverlay, DsShape.full)
                Box(Modifier.size(DeskLayout.DISC.dp).then(disc))
                DsIconButton(DsIcon.Visible, { f.quiet = false }, name = "Exit focus mode", shortcut = "Esc", iconSize = DsSize.iconChrome, shape = DsShape.full)
            }
        }
    }
}

/** While the laser is in hand: what it does. It takes no input, so the laser passes under it. */
@Composable
internal fun BoxScope.LaserHint(ctx: ShellContext) {
    val what = if (ctx.editor.laser.mode == LaserMode.Dot) "the dot goes when you lift" else "the trail fades when you lift"
    Row(
        // Clear of Focus mode's button at the end of the same line.
        Modifier.align(Alignment.BottomCenter).padding(start = 72.dp, end = 72.dp, bottom = DsSpace.lg)
            .background(DeskOverlay, DsShape.full).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DsIconImage(DsIcon.Laser, DeskLaserMark, Modifier.size(18.dp))
        Text("Laser pointer: $what", style = DsType.body, color = DeskOnOverlay)
    }
}

// ---- The docked side panel (Windows, wide window) ----

/** The narrowest window that holds the docked side panel. */
internal const val DOCK_MIN_WIDTH = 1100f
private val DOCK_WIDTH = 300.dp

/** Shows the docked panel, or hides it. A sheet standing in its place (Study, Beautify, pen settings) is closed first. */
fun AppState.toggleSidePanel() {
    val e = editor ?: return
    val away = shell.sheet != null || e.recallOpen || e.cardsOpen || shell.timerOpen || e.beautifyRequest != null
    val on = away || !settings.sidePanelOpen
    if (on) { shell.closeSheet(); e.recallOpen = false; e.cardsOpen = false; shell.timerOpen = false; e.beautifyRequest = null }
    settings.updateSidePanelOpen(on)
}

/** Pages, Contents (or Bookmarks) and History beside the page area, with the same content as their sheets. */
@Composable
internal fun DeskDock(layout: ShellLayout, ctx: ShellContext) {
    val c = Ds.colors
    val settings = ctx.app.settings
    val ids = listOf("pages", "contents", "history")
    val at = ids.indexOf(settings.sidePanelTab).coerceAtLeast(0)
    val shape = RoundedCornerShape(DeskRadius.panel)
    Column(
        Modifier.padding(DeskLayout.MARGIN.dp).width(DOCK_WIDTH).fillMaxHeight().background(c.surfaceRaised, shape).border(1.dp, c.outline, shape)
            .semantics { paneTitle = Words.say("Side panel") },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = DsSpace.sm, end = DsSpace.xs, top = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            DsSegmented(
                listOf("Pages", if (ctx.editor.pdfText != null) "Contents" else "Bookmarks", "History"), at,
                { settings.updateSidePanelTab(ids[it]) }, modifier = Modifier.weight(1f), fill = true,
            )
            DsIconButton(DsIcon.Close, { settings.updateSidePanelOpen(false) }, name = "Close side panel", shortcut = "F9")
        }
        CompositionLocalProvider(LocalDocked provides true) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (ids[at]) {
                    "pages" -> PagesSheet(layout, ctx, Modifier, Dp.Unspecified)
                    "contents" -> ContentsSheet(layout, ctx, Modifier, Dp.Unspecified)
                    else -> HistorySheet(layout, ctx, Modifier, Dp.Unspecified)
                }
            }
        }
    }
}
