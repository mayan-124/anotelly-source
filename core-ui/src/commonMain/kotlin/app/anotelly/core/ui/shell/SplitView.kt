package app.anotelly.core.ui.shell

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.PageLink
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** How wide a notebook tab is, and how much of it shows when the page needs the room. */
private const val TAB = 34f
private const val TAB_PEEK = 12f
/** Six colours, so tabs beside each other differ; white words are readable on all. */
private val TAB_COLOURS = listOf(0xFF2F3E9E, 0xFF1F7267, 0xFFA94B2A, 0xFF6B3F94, 0xFF8A6412, 0xFFA2365F).map { Color(it) }

/**
 * The notebooks at hand as index tabs on the left edge of the page, once there are two (docs/features/tabs-and-split.md): they stand
 * where the page's edge is and stay in view while it is scrolled. When the page is larger than the window they draw back to a narrow
 * strip; the pointer or a tap brings them out.
 */
@Composable
internal fun BoxScope.NotebookTabs(ctx: ShellContext) {
    val app = ctx.app; val editor = ctx.editor; val books = app.books; val vp = editor.viewport; val many = books.tabs.size >= 2
    val d = LocalDensity.current; val wide = with(d) { TAB.dp.toPx() }; val peek = with(d) { TAB_PEEK.dp.toPx() }
    // The page moves over just as far as its own margin is too narrow for the tabs.
    val span = vp.layout.maxWidth; val board = vp.layout.board
    SideEffect { if (!many) vp.leftCover = 0f }
    DisposableEffect(vp) { onDispose { vp.leftCover = 0f } }
    if (!many) return
    val now = editor.notebookId; val skin = deskTokens(Ds.colors.dark); val finger = LocalFingerSized.current
    val shape = RoundedCornerShape(topStart = DeskRadius.paper + 4.dp, bottomStart = DeskRadius.paper + 4.dp)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val w = constraints.maxWidth.toFloat()
        SideEffect { vp.leftCover = if (board) 0f else ((wide - PageLayout.GAP * w / span) / (1f - PageLayout.GAP / span)).coerceAtLeast(0f) }
        var out by remember { mutableStateOf(false) }
        val edge by remember(vp) { derivedStateOf { val p = vp.currentPage; if (p in 0 until vp.layout.size) vp.pageOriginX(p) else 0f } }
        val tight by remember(vp, wide) { derivedStateOf { edge < wide - 1f } }
        LaunchedEffect(tight) { if (!tight) out = false }
        val shown = if (tight && !out) peek else wide
        val top = with(d) { vp.topCover.toDp() } + DsSpace.lg; val foot = with(d) { ctx.shell.footCover.toDp() } + DsSpace.lg
        val room = (maxHeight - top - foot).value; val each = ((room - 40f) / books.tabs.size - 6f).coerceIn(if (finger) 72f else 60f, 132f)
        Column(
            Modifier.offset { IntOffset(maxOf(edge - wide, if (tight) shown - wide else 0f).toInt(), 0) }.padding(top = top, bottom = foot).besidePage(vp, with(d) { top.toPx() }).width(TAB.dp)
                .pointerInput(tight) { if (tight) awaitPointerEventScope { while (true) { val ev = awaitPointerEvent(PointerEventPass.Initial); when (ev.type) { PointerEventType.Enter -> out = true; PointerEventType.Exit -> if (ev.changes.none { it.pressed }) out = false; else -> Unit } } } }
                .verticalScroll(rememberScrollState()).blocksPen(editor, "notebookTabs").semantics { paneTitle = Words.say("Open notebooks") },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            books.tabs.forEachIndexed { i, t ->
                key(t.id) {
                    val on = t.id == now; var menu by remember { mutableStateOf(false) }
                    // With more tabs than fit, the one in use is always in view.
                    val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                    LaunchedEffect(on, i, books.tabs.size) { if (on) { withFrameNanos { }; view.bringIntoView() } }
                    // Drawn back over the page, the strip has no words, and the one in use is not of the paper it would vanish on.
                    val back = tight && !out
                    val fill = if (on && back) skin.colors.accent else if (on) LocalPaperColors.current.paper else TAB_COLOURS[i % TAB_COLOURS.size]; val ink = if (on) (if (prefersDarkOn(fill.toArgb())) Color(0xFF1D2433) else Color(0xFFF1F3F8)) else Color.White
                    Box(Modifier.bringIntoViewRequester(view)) {
                        // The one in use is of the page's own paper and joins it; the others lie a little behind.
                        Column(
                            // It reaches over the page's edge, so no line parts them.
                            Modifier.padding(start = if (on) 0.dp else 5.dp).then(if (on) Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width((TAB + 3f).dp) else Modifier.fillMaxWidth()).height(each.dp).then(if (on) Modifier.drawBehind { clipRect(right = size.width - 4.dp.toPx(), left = -40f, top = -40f, bottom = size.height + 40f) { softShadow(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())), DsElevation.Sheet.dp.toPx()) } } else Modifier.dsShadow(DsElevation.Sheet, shape)).background(fill, shape).clip(shape)
                                .combinedClickable(role = Role.Tab, onLongClick = { menu = true }) { if (tight && !out) out = true else if (on) menu = true else books.show(t.id) }
                                .pointerInput(Unit) { awaitPointerEventScope { while (true) { val ev = awaitPointerEvent(PointerEventPass.Initial); if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) { ev.changes.forEach { it.consume() }; menu = true } } } }
                                .semantics { contentDescription = Words.say("Notebook ${t.title}"); selected = on },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (on && !back) Box(Modifier.size(TAB.dp, 28.dp).clickable(role = Role.Button) { books.closeTab(t.id) }.semantics { contentDescription = Words.say("Close tab ${t.title}") }, contentAlignment = Alignment.Center) { DsIconImage(DsIcon.Close, ink.copy(alpha = .7f), Modifier.size(13.dp)) }
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (!back) Verbatim(t.title.ifBlank { "Untitled" }, style = if (on) DsType.bodyStrong else DsType.body, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.sideways(up = true).padding(horizontal = 6.dp))
                            }
                        }
                        LayerMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Move up") }, { books.move(i, i - 1); menu = false }, enabled = i > 0)
                            DropdownMenuItem({ Text("Move down") }, { books.move(i, i + 1); menu = false }, enabled = i < books.tabs.lastIndex)
                            DropdownMenuItem({ Text("Close tab") }, { menu = false; books.closeTab(t.id) })
                            DropdownMenuItem({ Text("Close other tabs") }, { books.closeOthers(t.id); menu = false })
                        }
                    }
                }
            }
            Box(Modifier.padding(start = 5.dp).fillMaxWidth().height(34.dp).background(skin.colors.surfaceRaised.copy(alpha = .9f), shape).clip(shape).clickable(role = Role.Button) { books.picking = OpenBooks.Pick.Tab }.semantics { contentDescription = Words.say("Open another notebook") }, contentAlignment = Alignment.Center) {
                if (!tight || out) DsIconImage(DsIcon.Add, skin.colors.onSurface, Modifier.size(16.dp))
            }
        }
    }
}

/** Puts [main] and the notebook beside it into the window: side by side when it is wide, above each other when it is tall. */
@Composable
internal fun SplitFrame(app: AppState, main: @Composable () -> Unit) {
    val books = app.books
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val side = books.side.takeIf { !app.focus.quiet }
            val across = maxWidth >= 640.dp && maxWidth > maxHeight * 0.95f
            val whole = if (across) constraints.maxWidth else constraints.maxHeight
            // One tree in both cases: the page, its pen and its undo history are not rebuilt when the pane opens.
            val pane: @Composable (Modifier) -> Unit = { m -> if (side != null) SidePane(app, side, m) }
            val handle: @Composable () -> Unit = { if (side != null) Divider(app, across, whole) }
            val part = if (side == null) 1f else 1f - books.share
            val page = remember { movableContentOf { main() } }
            if (across) Row(Modifier.fillMaxSize()) {
                if (books.sideFirst) { if (side != null) pane(Modifier.weight(books.share).fillMaxHeight()); handle() }
                Box(Modifier.weight(part).fillMaxHeight()) { page() }
                if (!books.sideFirst) { handle(); if (side != null) pane(Modifier.weight(books.share).fillMaxHeight()) }
            } else Column(Modifier.fillMaxSize()) {
                if (books.sideFirst) { if (side != null) pane(Modifier.weight(books.share).fillMaxWidth()); handle() }
                Box(Modifier.weight(part).fillMaxWidth()) { page() }
                if (!books.sideFirst) { handle(); if (side != null) pane(Modifier.weight(books.share).fillMaxWidth()) }
            }
        }
    }
    BookPicker(app)
}

@Composable
private fun Divider(app: AppState, across: Boolean, whole: Int) {
    val books = app.books
    val c = deskTokens(Ds.colors.dark).colors
    Box(
        (if (across) Modifier.width(14.dp).fillMaxHeight() else Modifier.height(14.dp).fillMaxWidth()).background(c.outline).semantics { contentDescription = Words.say("Resize the two halves") }
            .pointerInput(across, whole, books.sideFirst) {
                detectDragGestures(onDragEnd = { books.saveShare() }) { ch, d ->
                    ch.consume()
                    val by = (if (across) d.x else d.y) / whole
                    books.resize(books.share + if (books.sideFirst) by else -by)
                }
            },
        contentAlignment = Alignment.Center,
    ) { Box((if (across) Modifier.size(4.dp, 40.dp) else Modifier.size(40.dp, 4.dp)).background(c.outlineStrong, DsShape.full)) }
}

/** The notebook beside the page: scroll, zoom, follow, copy a page. It is never written in. */
@Composable
private fun SidePane(app: AppState, book: EditorState, modifier: Modifier) {
    val books = app.books
    val c = deskTokens(Ds.colors.dark).colors
    val measurerPainter = rememberElementPainterFor(book)
    val pdf = remember(book, book.pdfRevision) { if (book === app.editor) null else books.pdfPages?.invoke(book) }
    DisposableEffect(pdf) { onDispose { pdf?.close?.invoke() } }
    val stamps = LocalStampPainter.current
    val paper = LocalPaperColors.current.onDesk(c.dark)
    val list = rememberLazyListState(books.sideStart.coerceIn(0, (book.pages.size - 1).coerceAtLeast(0)))
    var zoom by remember(book) { mutableStateOf(1f) }
    val page by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.maxByOrNull { i -> minOf(i.offset + i.size, list.layoutInfo.viewportEndOffset) - maxOf(i.offset, 0) }?.index ?: list.firstVisibleItemIndex } }
    LaunchedEffect(book) { snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }.collect { seen -> book.loadPages(seen.mapNotNull { book.pages.getOrNull(it)?.id }) } }
    CompositionLocalProvider(LocalDsColors provides c) {
        Column(modifier.background(c.background).semantics { paneTitle = Words.say("Beside the page") }) {
            Row(Modifier.fillMaxWidth().background(c.surfaceRaised).windowInsetsPadding(WindowInsets.statusBars).padding(start = DsSpace.md, end = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { books.picking = OpenBooks.Pick.Side }) {
                    Verbatim(book.title, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Page ${page + 1} of ${book.pages.size}", style = DsType.caption, color = c.onSurfaceMuted)
                }
                DsIconButton(DsIcon.Convert, { books.swap(page) }, name = "Write in this one", iconSize = DsSize.iconChrome)
                var menu by remember { mutableStateOf(false) }
                Box {
                    DsIconButton(DsIcon.MoreHorizontal, { menu = true }, name = "More for this side", iconSize = DsSize.iconChrome)
                    LayerMenu(menu, { menu = false }) {
                        val here = book.pages.getOrNull(page)
                        DropdownMenuItem({ Text("Copy this page into my notebook") }, { menu = false; here?.let { copyPage(app, book, it.id) } }, enabled = here != null && here.pdfPageIndex == null)
                        DropdownMenuItem({ Text("Another notebook…") }, { menu = false; books.picking = OpenBooks.Pick.Side })
                        DropdownMenuItem({ Text("Zoom in") }, { zoom = (zoom * 1.25f).coerceAtMost(4f) })
                        DropdownMenuItem({ Text("Zoom out") }, { zoom = (zoom / 1.25f).coerceAtLeast(0.5f) })
                        DropdownMenuItem({ Text("Move to the other side") }, { menu = false; books.turn() })
                    }
                }
                DsIconButton(DsIcon.Close, { books.closeSide() }, name = "Close this side", iconSize = DsSize.iconChrome)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val across = rememberScrollState()
                val w = (maxWidth - 24.dp) * zoom
                LazyColumn(
                    Modifier.fillMaxSize().horizontalScroll(across).width(maxOf(maxWidth, w + 24.dp))
                        .transformable(rememberTransformableState { z, _, _ -> zoom = (zoom * z).coerceIn(0.5f, 4f) }, canPan = { false })
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) { val ev = awaitPointerEvent(PointerEventPass.Initial); if (ev.type == PointerEventType.Scroll && ev.keyboardModifiers.isCtrlPressed) { ev.changes.forEach { ch -> zoom = (zoom * if (ch.scrollDelta.y < 0) 1.1f else 1 / 1.1f).coerceIn(0.5f, 4f); ch.consume() } } } } },
                    state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    itemsIndexed(book.pages, key = { _, p -> p.id }) { _, p ->
                        Box(Modifier.width(w).aspectRatio((p.width / p.height).coerceIn(0.05f, 20f))) {
                            // Its own layer: scrolling moves the finished picture.
                            Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
                                @Suppress("UNUSED_EXPRESSION") book.version
                                val s = size.width / p.width
                                val sheet = paper.forPage(p)
                                drawRect(sheet.paper)
                                p.pdfPageIndex?.let { i -> (pdf?.image?.invoke(i, size.width) ?: book.pdfThumbnail?.invoke(i, size.width))?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium) } }
                                drawPageBackground(book, measurerPainter, p, 0f, 0f, s, sheet)
                                drawPageElements(book, measurerPainter, p.id, 0f, 0f, s, ElementLayer.Below, includeEditorOverlays = book === app.editor)
                                if (book.state.isLoaded(p.id)) clipRect { withTransform({ scale(s, s, Offset.Zero) }) { for (st in book.drawableStrokes(p.id)) drawModelStroke(st, stamps) } }
                                drawPageElements(book, measurerPainter, p.id, 0f, 0f, s, ElementLayer.Above, includeEditorOverlays = book === app.editor)
                            }
                            // Links to other places work here too.
                            for (e in book.elements(p.id)) e.link?.let(PageLink::decode)?.let { l ->
                                Box(Modifier.offset(w * ((e.x + e.w) / p.width) - 12.dp, w * (e.y / p.width) - 12.dp).size(26.dp).background(c.accent, DsShape.full).border(2.dp, c.surfaceRaised, DsShape.full)
                                    .clickable(role = Role.Button) { followBeside(app, book, l) }.semantics { contentDescription = Words.say("Follow link") }, contentAlignment = Alignment.Center) { DsIconImage(DsIcon.Link, c.onAccent, Modifier.size(13.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(book, books.sideJump) { books.sideJump?.let { list.scrollToItem(it.coerceIn(0, (book.pages.size - 1).coerceAtLeast(0))); books.sideJump = null } }
}

private fun followBeside(app: AppState, book: EditorState, l: PageLink) {
    when (l) {
        is PageLink.Page -> book.state.pageIndex(l.pageId).takeIf { it >= 0 }?.let { app.books.sideJump = it }
        is PageLink.Notebook -> app.books.openSide(l.notebookId)
        is PageLink.Model -> app.follow(l)
        is PageLink.Web -> app.shell.webLink = l.url
    }
}

/** Page [pageId] of [from], with its ink, pictures and paper, after the page on screen. */
private fun copyPage(app: AppState, from: EditorState, pageId: String) {
    val to = app.editor ?: return
    val page = from.state.page(pageId) ?: return
    app.launch {
        from.loadPages(listOf(pageId))
        val at = to.insertPages(from.state, listOf(page), to.viewport.currentPage)
        if (at >= 0) { to.viewport.animateToPage(at); app.message = "Page copied." }
    }
}

/** Chooses a notebook for a new tab or for the side. */
@Composable
private fun BookPicker(app: AppState) {
    val books = app.books
    val pick = books.picking ?: return
    val close = { books.picking = null }
    val colors = deskTokens(Ds.colors.dark).colors
    app.editor?.let { TrackOverlay(it) { close() } }
    CompositionLocalProvider(LocalDsColors provides colors) {
        var query by remember { mutableStateOf("") }
        val all by produceState<List<NotebookSummary>>(emptyList()) { value = books.choices() }
        BenchFrame(if (pick == OpenBooks.Pick.Side) "Show beside the page" else "Open in a new tab", close, wide = 520.dp, tall = 640.dp) {
            DeskSearchPill(query, { query = it }, "Search notebooks", Modifier.fillMaxWidth().padding(bottom = DsSpace.sm).tracksTyping(app.shell))
            LazyColumn(Modifier.weight(1f)) {
                if (pick == OpenBooks.Pick.Side) app.editor?.let { e -> item { PickRow("This notebook, another page", e.pages.size) { close(); books.openSide(e.notebookId, e.viewport.currentPage) } } }
                val shown = all.filter { it.id != app.editor?.notebookId && it.title.contains(query.trim(), ignoreCase = true) && !app.vault.isLocked(it.id) }
                items(shown.size, key = { shown[it].id }) { i -> PickRow(shown[i].title, shown[i].pageCount, own = true) { close(); if (pick == OpenBooks.Pick.Side) books.openSide(shown[i].id) else books.show(shown[i].id) } }
            }
        }
    }
}

@Composable
private fun PickRow(title: String, pages: Int, own: Boolean = false, run: () -> Unit) {
    val c = Ds.colors
    DsTarget(name = title, onClick = run, tooltip = false, fillWidth = true, shape = DsShape.small, visualHeight = 48.dp, look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsIconImage(DsIcon.Page, c.accent, Modifier.size(DsSize.iconChrome))
            if (own) Verbatim(title, Modifier.weight(1f), style = DsType.body, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) else Text(title, Modifier.weight(1f), style = DsType.bodyStrong, color = c.onSurface, maxLines = 1)
            Text(if (pages == 1) "1 page" else "$pages pages", style = DsType.caption, color = c.onSurfaceMuted)
        }
    }
}
