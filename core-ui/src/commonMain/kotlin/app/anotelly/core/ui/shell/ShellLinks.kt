package app.anotelly.core.ui.shell

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import app.anotelly.core.ui.design.ConfirmButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.PageLink
import app.anotelly.core.model.TextLines
import app.anotelly.core.model.Checklist
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import app.anotelly.core.model.headings
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/* Links on the page, the way back, and the outline from headings (docs/features/links-and-outline.md). */

private const val BADGE = 26

/** A round badge at the top right corner of every linked element in view. It opens the link with any tool, pen or finger. */
@Composable
internal fun LinkBadges(ctx: ShellContext) {
    val editor = ctx.editor
    editor.observeContent()
    val vp = editor.viewport
    val c = Ds.colors
    val half = with(LocalDensity.current) { (DsSize.touch / 2).toPx() }
    val dragging = editor.selectionPreview != null
    if (dragging) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        for (i in vp.rowsToDraw(h.toFloat())) {
            val page = editor.pages.getOrNull(i) ?: continue
            for (e in editor.elements(page.id)) {
                val link = e.link?.let(PageLink::decode) ?: continue
                if (editor.textEditing == e.id) continue
                // The element's top right corner, turned with it; for text, just after its first line.
                val line = if (e.type == app.anotelly.core.model.ElementKind.Text) editor.textRowsOf?.invoke(e)?.firstOrNull() else null
                val dx = if (line == null) e.w / 2 else (app.anotelly.core.model.TextLines.let { it.padding(e) + it.alignOffset(e, line) + line.width } + 11f / vp.scale * LocalDensity.current.density).coerceAtMost(e.w) - e.w / 2
                val dy = if (line == null) -e.h / 2 else app.anotelly.core.model.TextLines.let { it.padding(e) + it.lineHeight(e) / 2 } - e.h / 2
                val x = vp.pageToScreenX(i, e.centerX + dx * cos(e.rotation) - dy * sin(e.rotation))
                val y = vp.pageToScreenY(i, e.centerY + dx * sin(e.rotation) + dy * cos(e.rotation))
                if (x < 0f || y < 0f || x > w || y > h) continue
                key(e.id) {
                    DsTarget(
                        name = "Open link: ${editor.describeLink(link)}", shape = DsShape.full, visualHeight = BADGE.dp, visualMinWidth = BADGE.dp,
                        onClick = { if (link is PageLink.Web) ctx.shell.webLink = link.url else ctx.app.follow(link) },
                        modifier = Modifier.offset { IntOffset((x - half).roundToInt().coerceIn(0, (w - 2 * half.toInt()).coerceAtLeast(0)), (y - half).roundToInt().coerceAtLeast(0)) }.blocksPen(editor, "link-${e.id}"),
                        look = { s -> DsLook(stateColor(c.accent, c.onAccent, s), c.surfaceRaised, 2.dp) },
                    ) { DsIconImage(if (link is PageLink.Model) DsIcon.Cube else DsIcon.Link, c.onAccent, Modifier.size(15.dp)) }
                }
            }
        }
    }
}

/** The boxes of the to-do lists in view, for a tap with any tool and for screen readers. */
@Composable
internal fun ToDoBoxes(ctx: ShellContext) {
    val editor = ctx.editor
    // Only pages with a to-do list cost anything while scrolling.
    val some by remember(editor) { derivedStateOf { editor.version; editor.pages.any { p -> editor.elements(p.id).any { it.list == Checklist.LIST && it.locked != true } } } }
    if (!some || editor.selectionPreview != null) return
    editor.observeContent()
    val vp = editor.viewport; val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        for (i in vp.rowsToDraw(h.toFloat())) {
            val page = editor.pages.getOrNull(i) ?: continue
            for (e in editor.elements(page.id)) {
                if (e.list != Checklist.LIST || e.locked == true || editor.textEditing == e.id) continue
                val rows = editor.textRowsOf?.invoke(e) ?: continue; val words = Checklist.words(e.text.orEmpty()).split('\n')
                for ((k, row) in rows.withIndex()) {
                    if (!row.first) continue
                    val b = TextLines.checkBox(e, k); val dx = (b.left + b.right) / 2 - e.w / 2; val dy = (b.top + b.bottom) / 2 - e.h / 2; val cx = e.centerX + dx * cos(e.rotation) - dy * sin(e.rotation); val cy = e.centerY + dx * sin(e.rotation) + dy * cos(e.rotation)
                    val x = vp.pageToScreenX(i, cx); val y = vp.pageToScreenY(i, cy); if (x < 0f || y < 0f || x > w || y > h) continue
                    // Not larger than the line is high, so the words beside and the lines around stay free for the pen.
                    val side = maxOf(b.width * vp.scale * 1.25f, minOf(18f * density, TextLines.lineHeight(e) * vp.scale))
                    key(e.id, k) {
                        Box(Modifier.offset { IntOffset((x - side / 2).roundToInt(), (y - side / 2).roundToInt()) }.size(with(LocalDensity.current) { side.toDp() }).blocksPen(editor, "todo-${e.id}-$k")
                            .toggleable(row.done, role = Role.Checkbox, interactionSource = null, indication = null) { editor.tickAt(page.id, e, cx, cy) }.semantics { contentDescription = words.getOrElse(row.paragraph) { "" }.ifBlank { "To-do" } })
                    }
                }
            }
        }
    }
}

/** The linked words in view: a tap with any tool follows them. */
@Composable
internal fun WordLinks(ctx: ShellContext) {
    val editor = ctx.editor
    val some by remember(editor) { derivedStateOf { editor.version; editor.pages.any { p -> editor.elements(p.id).any { e -> e.spans.orEmpty().any { it.link != null } } } } }
    if (!some || editor.selectionPreview != null) return
    editor.observeContent()
    val vp = editor.viewport; val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        for (i in vp.rowsToDraw(h.toFloat())) {
            val page = editor.pages.getOrNull(i) ?: continue
            for (e in editor.elements(page.id)) {
                if (editor.textEditing == e.id) continue
                for ((k, at) in editor.wordLinksOf?.invoke(e).orEmpty().withIndex()) {
                    val (b, coded) = at; val link = PageLink.decode(coded) ?: continue
                    val dx = (b.left + b.right) / 2 - e.w / 2; val dy = (b.top + b.bottom) / 2 - e.h / 2
                    val x = vp.pageToScreenX(i, e.centerX + dx * cos(e.rotation) - dy * sin(e.rotation)); val y = vp.pageToScreenY(i, e.centerY + dx * sin(e.rotation) + dy * cos(e.rotation))
                    if (x < 0f || y < 0f || x > w || y > h) continue
                    val bw = b.width * vp.scale; val bh = b.height * vp.scale
                    key(e.id, k) {
                        Box(Modifier.offset { IntOffset((x - bw / 2).roundToInt(), (y - bh / 2).roundToInt()) }.size(with(density) { bw.toDp() }, with(density) { bh.toDp() }).graphicsLayer { rotationZ = e.rotation * 180f / kotlin.math.PI.toFloat() }
                            .blocksPen(editor, "words-${e.id}-$k").clickable(interactionSource = null, indication = null, role = Role.Button) { if (link is PageLink.Web) ctx.shell.webLink = link.url else ctx.app.follow(link) }
                            .semantics { contentDescription = Words.say("Open link: ${editor.describeLink(link)}") })
                    }
                }
            }
        }
    }
}

/** "Back to page 3" after following a link, until it is used or the library is opened. */
@Composable
internal fun WayBack(ctx: ShellContext, modifier: Modifier) {
    val to = ctx.app.trail.lastOrNull() ?: return
    val c = Ds.colors
    val label = if (to.notebookId == ctx.editor.notebookId) "Back to page ${to.pageNumber}" else "Back to ${to.title}"
    DsTarget(
        name = label, onClick = { ctx.app.goBackAlongTrail() }, modifier = modifier.padding(DsSpace.sm).blocksPen(ctx.editor, "wayBack"), shape = DsShape.full, tooltip = false,
        look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.accent, 1.5.dp) },
    ) {
        Row(Modifier.widthIn(max = 280.dp).padding(horizontal = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsIconImage(DsIcon.Back, c.accent, Modifier.size(18.dp))
            Text(label, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Shows a web address in full before it is opened outside the app: a notebook from someone else can hold any address. */
@Composable
internal fun WebLinkDialog(ctx: ShellContext) {
    val url = ctx.shell.webLink ?: return
    val open = LocalUriHandler.current
    val close = { ctx.shell.webLink = null }
    LayerAlertDialog(
        onDismissRequest = close,
        title = { Text(if (url.startsWith("mailto:")) "Write an email?" else "Open this address?") },
        text = { Text(url) },
        confirmButton = {
            ConfirmButton(onClick = {
                close()
                if (PageLink.web(url) != null) runCatching { open.openUri(url) }.onFailure { ctx.app.message = "No app could open the address." }
            }) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

/** The Link panel of the selection bar: a page, another notebook, or an address. */
@Composable
internal fun LinkPanel(ctx: ShellContext, close: () -> Unit) {
    val target = ctx.editor.linkTarget() ?: return
    LinkPicker(ctx, target.id, target.link?.let(PageLink::decode), ctx.editor.liveSelection()?.pageId) { ctx.editor.setLink(it); close() }
}

/** Chooses where a link goes: a page, another notebook or an address. [now] is where it goes already; null given to [set] removes it. */
@Composable
internal fun LinkPicker(ctx: ShellContext, of: Any, now: PageLink?, here: String?, set: (PageLink?) -> Unit) {
    val editor = ctx.editor
    var kind by remember(of) { mutableStateOf(when (now) { is PageLink.Notebook -> 1; is PageLink.Web -> 2; else -> 0 }) }
    var typed by remember(of) { mutableStateOf((now as? PageLink.Web)?.url.orEmpty()) }
    if (now != null) Text("Goes to ${editor.describeLink(now)}", style = DsType.body, color = Ds.colors.onSurfaceMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    DsSegmented(listOf("Page", "Notebook", "Web"), kind, { kind = it }, fill = true)
    when (kind) {
        0 -> {
            val titles = remember(editor.version) { editor.state.headings().groupBy { it.pageIndex } }
            Column {
                for ((i, p) in editor.pages.withIndex()) if (p.id != here) DsMenuItem(
                    "Page ${i + 1}", { set(PageLink.Page(p.id)) }, hint = titles[i]?.firstOrNull()?.title, checked = now == PageLink.Page(p.id),
                )
            }
            if (editor.pages.size < 2) Explain("This notebook has one page. Add another to link to it.")
        }
        1 -> {
            val books by produceState<List<NotebookSummary>?>(null, editor) { value = ctx.app.onStore { notebooks() }.filter { it.id != editor.notebookId } }
            Column { for (b in books.orEmpty().take(200)) DsMenuItem(b.title, { set(PageLink.Notebook(b.id)) }, checked = now == PageLink.Notebook(b.id)) }
            if (books?.isEmpty() == true) Explain("There is no other notebook yet.")
        }
        else -> {
            val url = PageLink.web(typed)
            ShellField(typed, { typed = it }, "Web address", ctx.shell, Modifier.fillMaxWidth(), onDone = { if (url != null) set(url) })
            if (typed.isNotBlank() && url == null) Explain("Type a web or mail address, like example.org.")
            DsButton("Set link", { set(url) }, kind = DsButtonKind.Primary, enabled = url != null, modifier = Modifier.fillMaxWidth())
        }
    }
    if (now != null) DsButton("Remove link", { set(null) }, kind = DsButtonKind.Quiet)
}

/** The notebook's own outline: every heading, by page. */
@Composable
internal fun HeadingRows(ctx: ShellContext, jumped: () -> Unit) {
    val editor = ctx.editor
    editor.observeContent()
    val rows = editor.state.headings()
    val c = Ds.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm)) {
        for (r in rows.take(500)) DsTarget(
            name = r.title, tooltip = false, fillWidth = true, shape = DsShape.small,
            onClick = { editor.viewport.goTo(r.pageIndex, r.y); jumped() },
            look = { i -> DsLook(stateColor(androidx.compose.ui.graphics.Color.Transparent, c.onSurface, i)) },
        ) {
            Row(Modifier.fillMaxWidth().padding(start = DsSpace.sm + 14.dp * r.level, end = DsSpace.sm, top = DsSpace.xs, bottom = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Verbatim(r.title, style = if (r.level == 0) DsType.bodyStrong else DsType.body, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("${r.pageIndex + 1}", style = DsType.caption, color = c.onSurfaceMuted, modifier = Modifier.padding(start = DsSpace.sm))
            }
        }
    }
}

/** The Heading panel of the selection bar: handwriting that is listed under Contents. The app reads it; the words can be corrected. */
@Composable
internal fun HeadingPanel(ctx: ShellContext, close: () -> Unit) {
    val editor = ctx.editor
    val ink = editor.headingInk()
    if (ink.isEmpty()) return
    val key = ink.map { it.id }
    val now = editor.inkHeading()
    var level by remember(key) { mutableStateOf(now?.heading ?: 2) }
    var title by remember(key) { mutableStateOf(now?.text.orEmpty()) }
    var typed by remember(key) { mutableStateOf(now != null) }
    var reading by remember(key) { mutableStateOf(now == null) }
    LaunchedEffect(key) {
        if (!reading) return@LaunchedEffect
        // Words that are shown in a font were read before.
        val known = editor.selectedInkText()
        val words = if (known.isNotEmpty() && known.flatMap { it.strokeIds.orEmpty() }.toSet().containsAll(key)) known.sortedBy { it.x }.joinToString(" ") { it.text.orEmpty() }
        else try { ctx.app.readLines(ink)?.sortedBy { it.first.top }?.joinToString(" ") { it.second } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        if (!typed) title = words.orEmpty().trim().take(120)
        reading = false
    }
    val done = { if (title.isNotBlank()) { editor.setInkHeading(title, level); close() } }
    DsSegmented(listOf("Title", "Heading", "Subheading"), level - 1, { level = it + 1 }, fill = true)
    ShellField(title, { title = it; typed = true }, if (reading) "Reading…" else "Words for the contents", ctx.shell, Modifier.fillMaxWidth(), onDone = done)
    Help("Listed under Contents. Your handwriting stays as it is.")
    DsButton(if (now == null) "Make heading" else "Save", done, kind = DsButtonKind.Primary, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth())
    if (now != null) DsButton("Remove heading", { editor.setInkHeading("", null); close() }, kind = DsButtonKind.Quiet)
}
