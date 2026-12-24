package app.anotelly.core.ui

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.*
import app.anotelly.core.ui.shell.Bench
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PictureSettings(val side: Int = 2400, val quality: Int = 90, val hold: Boolean = true, val destination: Int = 0) {
    fun encode() = "$side,$quality,$hold,$destination"
    companion object {
        fun read(raw: String?): PictureSettings {
            val v = raw.orEmpty().split(',')
            return PictureSettings(if (v.first() == "4096") 4096 else 2400,
                v.getOrNull(1)?.toIntOrNull()?.coerceIn(60,100) ?: 90, v.getOrNull(2) != "false",
                v.getOrNull(3)?.toIntOrNull()?.coerceIn(0,3) ?: 0)
        }
    }
}

fun sampleFactor(w: Int, h: Int, side: Int): Int {
    require(w > 0 && h > 0 && w.toLong()*h <= 100_000_000 && maxOf(w,h) <= 65535) { "Invalid dimensions or over 100 megapixels" }
    var factor = 1
    while (maxOf(w,h) / factor >= side * 2 || w.toLong()*h / factor / factor > 18_000_000) factor *= 2
    return factor
}

const val PAGE_PICTURE_BYTES = 64L * 1024 * 1024

/** Read dimensions without decoding our stored PNG and JPEG assets. */
fun pictureBytes(bytes: ByteArray): Long {
    fun at(i: Int) = bytes[i].toInt() and 255
    fun short(i: Int) = at(i)*256 + at(i+1)
    if (bytes.size < 24) return 0
    if (short(0) == 0x8950) return 4L*short(18)*short(22)
    if (short(0) != 0xffd8) return 0
    var i = 2
    while (i+9 < bytes.size && at(i) == 255) {
        if (at(i+1) in 192..195) return 4L*short(i+5)*short(i+7)
        i += 2 + short(i+2)
    }
    return 0
}

fun EditorState.pictureUsage(pageId: String, added: List<Asset> = emptyList(), omit: String? = null, paper: Boolean = false): Long {
    val ids = elements(pageId).filter { it.id != omit }.mapNotNull { it.assetId }.toMutableSet()
    if (!paper) state.page(pageId)?.background?.let { ids.add(it) }
    return ids.sumOf { state.asset(it)?.let { a -> pictureBytes(a.bytes) } ?: 0L } +
        added.distinctBy { it.id }.filter { it.id !in ids }.sumOf { pictureBytes(it.bytes) }
}

internal fun EditorState.fits(pageId: String, assets: List<Asset>, omit: String? = null, paper: Boolean = false): Boolean {
    if (pictureUsage(pageId, assets, omit, paper) <= PAGE_PICTURE_BYTES) return true
    searchApp?.message = "This page would exceed 64 MiB of pictures. Choose a smaller size or a new page."
    return false
}

internal fun EditorState.assetFor(img: PickedImage, pending: List<Asset> = emptyList()) =
    (state.assets.values.asSequence() + pending.asSequence()).firstOrNull { it.bytes.contentEquals(img.bytes) }
        ?: Asset(newId(), img.mime, img.bytes)

data class Placement(val id: String, val x: Float, val y: Float)

fun EditorState.placement(pointer: Offset? = null): Placement? = with(viewport) {
    if (layout.size != pages.size) return null
    val visible = pages.indices.filter { pageOriginY(it) <= viewHeight && pageToScreenY(it,pages[it].height) >= 0f }
    val i = if (pointer == null) currentPage else visible.minByOrNull {
        val p = pages[it]
        val dx = pointer.x - pointer.x.coerceIn(pageOriginX(it), pageToScreenX(it,p.width))
        val dy = pointer.y - pointer.y.coerceIn(pageOriginY(it), pageToScreenY(it,p.height))
        dx*dx + dy*dy
    } ?: currentPage
    val p = pages.getOrNull(i) ?: return null
    val x = pointer?.x ?: (maxOf(0f,pageOriginX(i)) + minOf(viewWidth,pageToScreenX(i,p.width))) / 2
    val y = pointer?.y ?: (maxOf(0f,pageOriginY(i)) + minOf(viewHeight,pageToScreenY(i,p.height))) / 2
    Placement(p.id, screenToPageX(i,x).coerceIn(0f,p.width), screenToPageY(i,y).coerceIn(0f,p.height))
}

fun EditorState.placePictures(at: Placement, images: List<PickedImage>, box: Rect? = null, newPages: Boolean = false, extra: List<Operation.AddPage> = emptyList(), drop: String? = null, link: String? = null) {
    val page = state.page(at.id) ?: return
    val assets = mutableListOf<Asset>()
    val ids = mutableSetOf<String>()
    val ops = mutableListOf<Operation>()
    for ((i,img) in images.withIndex()) {
        val asset = assetFor(img, assets)
        if (!newPages && !fits(at.id, assets + asset)) continue
        if (state.asset(asset.id) == null && assets.none { it.id == asset.id }) ops += Operation.PutAsset(asset)
        assets += asset
        if (newPages) {
            val width = state.meta.pageSize.width
            ops += Operation.AddPage(PageInfo(newId(),Template.Custom,width,width*img.height/img.width,background = asset.id),state.pageIndex(at.id)+1+i)
            continue
        }
        val aspect = img.height.toFloat()/img.width
        val w = minOf(if (box == null) page.width*.6f else page.width,page.height/aspect,box?.width ?: minOf(240f,img.width.toFloat()),(box?.height ?: page.height)/aspect)
        val h = minOf(page.height,w*aspect)
        val shift = i * minOf(page.width,page.height) * .025f
        val x = (box?.left ?: (at.x-w/2)).coerceIn(0f,page.width-w)
        val y = (box?.top ?: (at.y-h/2)).coerceIn(0f,page.height-h)
        val e = PageElement(newId(),"image",
            (x + if (x+w+shift <= page.width) shift else -shift).coerceIn(0f,page.width-w),
            (y + if (y+h+shift <= page.height) shift else -shift).coerceIn(0f,page.height-h),w,h,assetId=asset.id,link=link)
        ids += e.id
        ops += Operation.PutElement(at.id,e)
    }
    ops += extra
    if (ops.isEmpty()) return
    drop?.let { ops += Operation.DeletePage(it) }
    perform(ops,HistoryKind.Paste,if (extra.isEmpty()) "Insert pictures" else "Import files")
    if (ids.isNotEmpty()) selection = Selection(at.id, emptySet(), ids)
    else viewport.animateToPage((extra.firstOrNull()?.index ?: (state.pageIndex(at.id)+1)).coerceIn(0,pages.lastIndex))
}

class PictureSource(val name: String, val load: (PictureSettings) -> PickedImage)
class Capture(val app: AppState) {
    var encode: ((Pixels,PictureSettings,Boolean) -> PickedImage)? = null
    var edit by mutableStateOf<PictureSession?>(null)
    var camera: ((Boolean) -> Unit)? = null
    var cameraChoice by mutableStateOf(false)
    var pickSeveral: (() -> Unit)? = null
    var pickPdf: (() -> Unit)? = null
    var copyPdf: ((String,String,List<Int>) -> Int)? = null
    var share by mutableStateOf<ShareRequest?>(null)
    var pdf by mutableStateOf<PdfRequest?>(null)
    var writeMarker: ((String) -> Unit)? = null
    var readClipboard: ((Placement) -> Unit)? = null
    var copyImage: ((Asset) -> Unit)? = null
    /** Draws only the selected things of one page as a PNG (platform renderers; selection batch). */
    var renderSelection: ((SelectionPictureRequest) -> ByteArray?)? = null
    /** Android: the share sheet; Windows: Save As. Given the PNG and a suggested file name. */
    var sharePicture: ((ByteArray, String) -> Unit)? = null
    /** Keeps the PNG as a file the user can find (Android: Pictures; Windows: Save As). */
    var savePicture: ((ByteArray, String) -> Unit)? = null
    /** Asks where to and writes a recording as a WAV file. */
    var saveSound: ((EditorState, app.anotelly.core.model.audio.Recording) -> Unit)? = null
    var pointer: Offset? = null
    var hover by mutableStateOf<Offset?>(null)
    var origin = Offset.Zero
    var progress by mutableStateOf<String?>(null)
    var cancel: (() -> Unit)? = null
    private val serial = Mutex()

    fun run(label: String, release: () -> Unit = {}, block: suspend Capture.() -> Unit) = app.launch {
        try {
            serial.withLock {
                val job = currentCoroutineContext().job
                val timer = launch {
                    delay(1000)
                    while (share != null || pdf != null) delay(100)
                    progress = label
                    cancel = { job.cancel() }
                }
                try { block() } catch (_: OutOfMemoryError) {
                    app.message = "Insufficient memory to open this file."
                } finally { timer.cancel(); progress = null; cancel = null }
            }
        } finally { release() }
    }

    suspend fun decode(sources: List<PictureSource>): List<PickedImage> {
        val options = app.settings.pictures
        val images = mutableListOf<PickedImage>()
        val errors = mutableListOf<String>()
        var bytes = 0L
        for ((i,source) in sources.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (progress != null) progress = "Reading ${i+1} of ${sources.size} · ${source.name}"
            try {
                val image = withContext(Dispatchers.Default) { source.load(options) }
                require(bytes + image.bytes.size <= 48L*1024*1024) { "Combined pictures exceed 48 MiB" }
                images += image
                bytes += image.bytes.size
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errors += "${source.name}: ${e.message ?: "Unreadable picture"}" }
        }
        if (errors.isNotEmpty()) app.message = errors.joinToString("\n")
        return images
    }

    suspend fun pictures(sources: List<PictureSource>, at: Placement?, pages: Boolean = false) {
        val editor = app.editor
        val images = decode(sources)
        if (images.isNotEmpty() && app.editor === editor) place(sources,images,at,pages)
    }

    suspend fun place(sources: List<PictureSource>,images: List<PickedImage>,at: Placement?,pages: Boolean,
                      extra: List<Operation.AddPage> = emptyList()) {
        // With the scanner open, photos go there.
        (app.shell.bench as? Bench.Scan)?.takeIf { images.isNotEmpty() }?.let { it.job.add(images); return }
        if (images.isNotEmpty() || extra.isNotEmpty()) {
            if (app.editor == null) {
                val id = app.onStore { createNotebook(sources.first().name.substringBeforeLast('.'), template = Template.Blank) }
                app.openNotebook(id)
                while (app.busy) delay(20)
            }
            val editor = app.editor ?: error("Could not open notebook")
            editor.placePictures(at ?: editor.placement() ?: editor.pages.first().let { Placement(it.id,it.width/2,it.height/2) }, images, newPages = pages, extra = extra)
        }
    }
}

fun EditorState.pasteContent(at: Placement, text: String?) {
    if (InkClipboard.matches(text)) {
        val b = clipboardBounds()
        paste(at.id,at.x-(b?.width ?: 0f)/2,at.y-(b?.height ?: 0f)/2)
    } else if (!text.isNullOrBlank()) {
        val p = state.page(at.id) ?: return
        val w = p.width*.6f
        val h = minOf(p.height, tools.textSize*1.4f*(1+text.take(65536).count { it == '\n' }))
        val e = newTextBox(at.x.coerceAtMost(p.width-w),at.y.coerceAtMost(p.height-h),w,h).copy(text=text.take(65536))
        perform(listOf(Operation.PutElement(at.id,e)),HistoryKind.Paste,"Paste text")
        selection = Selection(at.id,emptySet(),setOf(e.id))
    } else searchApp?.message = "No text, picture or file on the clipboard."
}

/** Resolve references by content, including when two notebooks happen to use the same id. */
internal class AssetTransfer(private val state: NotebookState, private val lookup: (String) -> Asset?) {
    private val mapped = mutableMapOf<String,String>()
    private val added = mutableListOf<Asset>()
    val operations get() = added.map { Operation.PutAsset(it) }

    fun id(old: String?): String? {
        if (old == null) return null
        return mapped.getOrPut(old) {
            val asset = lookup(old) ?: return old
            val match = (state.assets.values.asSequence()+added.asSequence()).firstOrNull {
                it === asset || it.mime == asset.mime && it.bytes.contentEquals(asset.bytes)
            }
            if (match != null) match.id else {
                val next = if (state.asset(old) == null) asset else Asset(newId(),asset.mime,asset.bytes)
                added += next
                next.id
            }
        }
    }
    fun remap(e: PageElement) = e.copy(assetId=id(e.assetId),sourceAssetId=id(e.sourceAssetId),outlineAsset=id(e.outlineAsset))
}
