package app.anotelly.core.ui.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.PictureEdit
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One photo on its way to being a page. */
@Stable
class ScanSheet(val photo: PickedImage) {
    var edit by mutableStateOf(PictureEdit())
    var look by mutableStateOf(ScanLook.Document)
    var strength by mutableStateOf(.5f)
    /** Null while the paper is being looked for. */
    var found by mutableStateOf<Boolean?>(null)
    var thumb by mutableStateOf<ImageBitmap?>(null)
}

/** The photos taken so far. Pictures that arrive while the scanner is open (camera, files, dropped) come here instead of onto the page. */
@Stable
class ScanJob(private val capture: Capture) {
    val sheets = mutableStateListOf<ScanSheet>()
    var at by mutableIntStateOf(0)
    var newBook by mutableStateOf(false)

    fun add(photos: List<PickedImage>) {
        val room = MAX - sheets.size
        if (photos.size > room) capture.app.message = "A scan can have $MAX pages. Add these first, then scan the rest."
        val before = sheets.lastOrNull()
        for (p in photos.take(maxOf(0, room))) {
            // A new photo starts with the look chosen for the one before it.
            val s = ScanSheet(p).also { n -> before?.let { n.look = it.look; n.strength = it.strength } }
            sheets += s; at = sheets.lastIndex
            capture.app.launch {
                val corners = withContext(Dispatchers.Default) { decodeImage(p.bytes)?.let { Paper.find(it.pixels()) } }
                if (corners != null) { val e = PictureEdit(corners = Paper.inside(corners)); if (e.validQuad() && s.edit == PictureEdit()) s.edit = e }
                s.found = corners != null
            }
        }
    }
    fun remove(i: Int) { sheets.removeAt(i); at = at.coerceIn(0, maxOf(0, sheets.lastIndex)) }
    fun move(by: Int) { val to = at + by; if (to in sheets.indices) { sheets.add(to, sheets.removeAt(at)); at = to } }

    internal suspend fun develop(s: ScanSheet, side: Int, small: Boolean): PickedImage = withContext(Dispatchers.Default) {
        val whole = decodeImage(s.photo.bytes) ?: error("Unreadable picture")
        val flat = whole.pixels().render(s.edit, side)
        val opaque = Pixels(flat.width, flat.height, IntArray(flat.data.size) { i -> flat.data[i].let { c -> if (c ushr 24 == 255) c else -1 } })
        val settings = capture.app.settings.pictures
        capture.encode!!(Paper.clean(opaque, s.look, s.strength), if (small) settings else settings.copy(side = maxOf(settings.side, side)), !small)
    }

    fun finish(title: String, close: () -> Unit) {
        val list = sheets.toList(); val app = capture.app; val editor = app.editor ?: return
        val after = editor.placement() ?: return
        close()
        capture.run("Making pages") {
            val pages = list.mapIndexed { i, s -> if (progress != null) progress = "Page ${i + 1} of ${list.size}"; develop(s, app.settings.pictures.side, false) }
            if (newBook) {
                val id = app.onStore { createNotebook(title, template = Template.Blank) }
                app.switchTo(id)
                while (app.busy) delay(20)
                val e = app.editor?.takeIf { it.notebookId == id } ?: return@run
                val blank = e.pages.first().id
                e.placePictures(Placement(blank, 0f, 0f), pages, newPages = true, drop = blank)
            } else if (app.editor === editor && editor.state.page(after.id) != null) editor.placePictures(after, pages, newPages = true)
            app.message = if (pages.size == 1) "1 page added." else "${pages.size} pages added."
        }
    }
    companion object { const val MAX = 40 }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanBench(ctx: ShellContext, bench: Bench.Scan, close: () -> Unit) {
    val c = Ds.colors
    val job = bench.job
    val capture = ctx.app.capture
    val sheet = job.sheets.getOrNull(job.at)
    var corners by remember { mutableStateOf(false) }
    val n = job.sheets.size
    BenchFrame("Scan", close, wide = 1000.dp, tall = 900.dp, action = when (n) { 0 -> null; 1 -> "Add 1 page"; else -> "Add $n pages" }, onAction = { job.finish("Scan ${formatDate(ctx.app.clock())}", close) }, enabled = job.sheets.all { it.found != null }) {
        if (sheet == null) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(DsSpace.md, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                DsIconImage(DsIcon.Scan, c.accent, Modifier.size(56.dp))
                Text("Photograph each sheet. The paper is found, straightened and cleaned.", style = DsType.body, color = c.onSurface)
                Text("A dark table and even light work best.", style = DsType.caption, color = c.onSurfaceMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { SourceButtons(capture, true) }
            }
            return@BenchFrame
        }
        val full by produceState<ImageBitmap?>(null, sheet) { value = withContext(Dispatchers.Default) { decodeImage(sheet.photo.bytes) } }
        var shown by remember(sheet) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(sheet, sheet.edit, sheet.look, sheet.strength, sheet.found) {
            if (sheet.found == null) return@LaunchedEffect
            delay(60)
            shown = withContext(Dispatchers.Default) { decodeImage(job.develop(sheet, 1000, true).bytes) }
            sheet.thumb = shown
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(c.surfaceSunken, DsShape.medium).padding(DsSpace.md), contentAlignment = Alignment.Center) {
            var handle by remember(sheet) { mutableIntStateOf(0) }
            val image = if (corners) full else shown
            if (image == null) CircularProgressIndicator()
            else if (corners) CropCanvas(image, sheet.edit, "Corners", handle, { handle = it }, { sheet.edit = it }) { dx, dy -> sheet.edit = sheet.edit.dragHandle(handle, dx, dy, true, 0f) }
            else Image(image, "Page ${job.at + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (sheet.found == false && !corners) Text("The paper's edges were not clear. Set the corners by hand.", style = DsType.caption, color = c.danger, modifier = Modifier.padding(top = DsSpace.xs))
        FlowRow(Modifier.fillMaxWidth().padding(top = DsSpace.sm), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsChip("Corners", corners, { corners = !corners }, checkMark = false)
            for (l in ScanLook.entries) DsChip(l.label, sheet.look == l, { sheet.look = l; corners = false }, checkMark = false)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (sheet.look != ScanLook.Photo) { Text("Strength", style = DsType.caption, color = c.onSurfaceMuted); Slider(sheet.strength, { sheet.strength = it }, Modifier.weight(1f).widthIn(max = 260.dp).padding(horizontal = DsSpace.sm).semantics { contentDescription = Words.say("Strength") }) } else Spacer(Modifier.weight(1f))
            DsIconButton(DsIcon.Redo, { sheet.edit = sheet.edit.copy(turns = (sheet.edit.turns + 1) % 4); corners = false }, name = "Turn this page")
            DsIconButton(DsIcon.ChevronLeft, { job.move(-1) }, name = "Move earlier", enabled = job.at > 0)
            DsIconButton(DsIcon.Forward, { job.move(1) }, name = "Move later", enabled = job.at < n - 1)
            DsIconButton(DsIcon.Delete, { job.remove(job.at) }, name = "Remove this page")
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = DsSpace.xs), Arrangement.spacedBy(DsSpace.sm), Alignment.CenterVertically) {
            job.sheets.forEachIndexed { i, s ->
                val on = i == job.at
                Box(Modifier.size(54.dp, 72.dp).background(c.surfaceSunken, DsShape.small).border(if (on) 2.dp else 1.dp, if (on) c.accent else c.outline, DsShape.small).clickable { job.at = i }
                    .semantics { contentDescription = Words.say("Page ${i + 1}"); selected = on }, contentAlignment = Alignment.Center) {
                    s.thumb?.let { Image(it, null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit) } ?: Text("${i + 1}", style = DsType.body, color = c.onSurfaceMuted)
                }
            }
            SourceButtons(capture, false)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = DsSpace.md), Arrangement.spacedBy(DsSpace.sm), Alignment.CenterVertically) {
            DsChip("After this page", !job.newBook, { job.newBook = false }, checkMark = false)
            DsChip("New notebook", job.newBook, { job.newBook = true }, checkMark = false)
        }
    }
}

@Composable
private fun SourceButtons(capture: Capture, primary: Boolean) {
    capture.camera?.let { DsButton(if (primary) "Take photo" else "Another photo", { it(true) }, kind = if (primary) DsButtonKind.Primary else DsButtonKind.Quiet) }
    DsButton("Choose pictures", { capture.pickSeveral?.invoke() }, kind = if (primary && capture.camera == null) DsButtonKind.Primary else DsButtonKind.Quiet)
}
