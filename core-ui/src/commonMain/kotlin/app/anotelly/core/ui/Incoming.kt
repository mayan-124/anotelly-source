package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import app.anotelly.core.ui.design.Verbatim
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.*
import app.anotelly.core.storage.NotebookSummary
import kotlinx.coroutines.*

class Incoming(
    val name: String,
    val picture: PictureSource? = null,
    val sizes: (() -> List<PageSize>)? = null,
    val append: ((String,List<Int>) -> Int)? = null,
    val archive: (suspend () -> String)? = null,
    val dispose: () -> Unit,
)
class ShareRequest(val names: List<String>,val books: List<NotebookSummary>,val default: Int) {
    val answer = CompletableDeferred<Pair<Int,String?>?>()
}
class PdfRequest(val name: String,val count: Int,val fresh: Boolean) {
    val answer = CompletableDeferred<Pair<List<Int>,Int>?>()
}

fun pageRange(raw: String, count: Int): List<Int>? {
    if (count !in 1..5000 || raw.length > 2048) return null
    if (raw.isBlank()) return (0 until count).toList()
    val result = linkedSetOf<Int>()
    for (part in raw.split(',')) {
        val ends = part.split('-')
        if (ends.size > 2) return null
        val a = ends.first().trim().toIntOrNull() ?: return null
        val b = ends.last().trim().toIntOrNull() ?: return null
        if (a !in 1..count || b !in a..count) return null
        for (n in a..b) result += n-1
    }
    return result.toList()
}

private suspend fun AppState.switchTo(id: String) {
    if (editor?.notebookId == id) return
    if (editor != null) closeNotebook()
    openNotebook(id)
    while (busy) delay(25)
    check(editor?.notebookId == id) { "Cannot open the destination notebook" }
}

fun Capture.receive(inputs: List<() -> Incoming>, at: Placement?, ask: Boolean, release: () -> Unit = {}) =
    run("Reading shared files",release) {
        val files = mutableListOf<Incoming>()
        val errors = mutableListOf<String>()
        try {
            require(inputs.size <= 32) { "Choose up to 32 files at a time" }
            for (load in inputs) {
                try { withContext(Dispatchers.Default) { files.add(load()) } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { errors += e.message ?: "Unreadable file" }
            }
            while (app.busy || (ask && ((app.editor?.dialogsOpen ?: 0) > 0 || app.restorePreview != null))) {
                progress = null
                delay(100)
            }
            val media = files.filter { it.archive == null }
            var destination = if (app.editor == null) 3 else 0
            if (ask && media.isNotEmpty()) {
                val initial = if (media.singleOrNull()?.sizes != null) 3 else app.settings.pictures.destination
                val request = ShareRequest(media.map { it.name },app.onStore { notebooks() },if (app.editor == null && initial < 2) 3 else initial)
                share = request
                val answer = try { request.answer.await() } finally { share = null } ?: return@run
                destination = answer.first
                app.settings.updatePictures(app.settings.pictures.copy(destination=destination))
                answer.second?.let { app.switchTo(it) }
            }
            val photos = media.mapNotNull { it.picture }
            val before = app.editor
            val images = decode(photos)
            check(before === app.editor) { "The destination changed while importing" }
            val pending = mutableListOf<Operation.AddPage>()
            var receiver = app.editor
            for (file in media) {
                try {
                    if (file.sizes == null) continue
                    val sizes = withContext(Dispatchers.Default) { file.sizes.invoke() }
                    val fresh = destination == 3
                    val request = PdfRequest(file.name,sizes.size,fresh)
                    pdf = request
                    val choice = try { request.answer.await() } finally { pdf = null } ?: continue
                    val indexes = choice.first
                    val selected = indexes.map { sizes[it] }
                    if (fresh) {
                        val id = newId()
                        withContext(Dispatchers.Default) { file.append!!(id,indexes) }
                        app.onStore { createNotebook(file.name.substringBeforeLast('.'),pageSize=selected.first(),
                            pdf=PdfRef(PDF_FILE_NAME,selected.size),pdfPageSizes=selected,id=id) }
                        app.switchTo(id)
                        receiver = app.editor
                        destination = 0
                    } else {
                        val e = app.editor ?: error("Open a notebook first")
                        val target = at?.id ?: e.pages.getOrNull(e.viewport.currentPage)?.id
                        val start = withContext(Dispatchers.Default) { file.append!!(e.notebookId,indexes) }
                        check(app.editor === e) { "The notebook was closed" }
                        val pos = when(choice.second) { 1 -> 0; 2 -> e.pages.size; else -> (target?.let(e.state::pageIndex) ?: -1)+1 }
                        e.pdfChanged(start+selected.size)
                        val insert = pending.fold(pos) { next,added -> if (added.index <= next) next+1 else next }
                        pending += selected.mapIndexed { i,size ->
                            Operation.AddPage(PageInfo(newId(),Template.Blank,size.width,size.height,start+i),insert+i)
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { errors += file.name + ": " + (e.message ?: "Cannot import file") }
            }
            check(receiver === app.editor) { "The destination changed while importing" }
            if (destination == 3 && images.isNotEmpty()) app.closeNotebook()
            if (pending.isNotEmpty() && images.isEmpty()) {
                val editor = app.editor ?: error("Open a notebook first")
                editor.perform(pending,HistoryKind.Page,"Add PDF pages")
                editor.viewport.animateToPage(pending.first().index)
            } else if (images.isNotEmpty()) place(photos,images,at,destination == 1,pending)
            for (file in files) {
                val archive = file.archive ?: continue
                try {
                    val id = archive()
                    app.library.refresh()
                    app.switchTo(id)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { errors += file.name+": "+(e.message ?: "Invalid notebook") }
            }
        } finally {
            files.forEach { it.dispose() }
            if (errors.isNotEmpty()) app.message = errors.joinToString("\n")
        }
    }

private fun EditorState.pdfChanged(count: Int) {
    performWithoutUndo(listOf(Operation.EditMeta(MetaKeys.PDF,MetaKeys.pdfValue(PDF_FILE_NAME,count))))
    pdfRevision++
    pdfTexts.invalidate()
    pdfSearch.clear()
}

fun EditorState.addPdfPages(start: Int, sizes: List<PageSize>, at: Int) {
    pdfChanged(start+sizes.size)
    perform(sizes.mapIndexed { i,s -> Operation.AddPage(PageInfo(newId(),Template.Blank,s.width,s.height,start+i),at+i) },
        HistoryKind.Page,"Add PDF pages")
    viewport.animateToPage(at)
}

internal fun EditorState.insertWithPdf(source: NotebookState, chosen: List<PageInfo>, after: Int, done: (Int) -> Unit) {
    val indexes = chosen.mapNotNull { it.pdfPageIndex }
    if (indexes.isEmpty()) { done(insertPages(source,chosen,after)); return }
    val c = searchApp?.capture ?: return
    if (pendingPdfPageCopy != null) return
    val anchorId = pages.getOrNull(after)?.id
    val request = Any()
    pendingPdfPageCopy = request
    c.run("Copying PDF pages", release = {
        if (pendingPdfPageCopy === request) pendingPdfPageCopy = null
    }) {
        if (app.editor !== this@insertWithPdf) return@run
        val start = withContext(Dispatchers.Default) { copyPdf!!(source.meta.id,notebookId,indexes) }
        if (app.editor !== this@insertWithPdf) return@run
        // Resolve the original page after the async copy. If it was deleted, preserve the old slot
        // fallback: the backing PDF pages were already appended and cannot be rolled back here.
        val liveAfter = anchorId?.let { state.pageIndex(it).takeIf { index -> index >= 0 } } ?: after
        pdfChanged(start+indexes.size)
        done(insertPages(source,chosen,liveAfter,start))
    }
}

@Composable
internal fun ImportChoices(c: Capture) {
    c.share?.let { r ->
        var dest by remember(r) { mutableIntStateOf(r.default) }
        var book by remember(r) { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest={ r.answer.complete(null) }, title={ Text("Add to Anotelly") },
            text={ Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(r.names.joinToString(", "))
                Text("New pages follow the current page. PDF pages keep their text.")
                destinations.forEachIndexed { i,label ->
                    FilterChip(dest==i,{ dest=i },{ Text(label) },enabled=i>=2 || c.app.editor!=null)
                }
                if (dest==2) for (b in r.books) FilterChip(book==b.id,{ book=b.id },{ Verbatim(b.title) })
            } }, confirmButton={ ConfirmButton({ r.answer.complete(dest to book.takeIf { dest==2 }) },enabled=dest!=2 || book!=null) { Text("Continue") } },
            dismissButton={ TextButton({ r.answer.complete(null) }) { Text("Cancel") } })
    }
    c.pdf?.let { r ->
        var raw by remember(r) { mutableStateOf("") }
        var pos by remember(r) { mutableIntStateOf(0) }
        val pages = pageRange(raw,r.count)
        AlertDialog(onDismissRequest={ r.answer.complete(null) },title={ Text("Add PDF pages") },
            text={ Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(r.name+" · "+r.count+" pages")
                OutlinedTextField(raw,{ raw=it },label={ Text("All pages, or 1-3, 5") },isError=pages==null)
                if (!r.fresh) listOf("After this page","Start","End").forEachIndexed { i,label ->
                    FilterChip(pos==i,{ pos=i },{ Text(label) })
                }
            } },confirmButton={ ConfirmButton({ pages?.let { r.answer.complete(it to pos) } },enabled=pages!=null) { Text("Add") } },
            dismissButton={ TextButton({ r.answer.complete(null) }) { Text("Cancel") } })
    }
}
