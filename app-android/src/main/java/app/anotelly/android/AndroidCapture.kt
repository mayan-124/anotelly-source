package app.anotelly.android

import app.anotelly.core.storage.writeWhole
import app.anotelly.android.export.PageRenderer
import android.app.Activity
import android.content.*
import android.net.Uri
import android.view.DragEvent
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import app.anotelly.core.ui.*
import app.anotelly.core.storage.IncomingFile
import app.anotelly.android.pdf.PdfAppend
import app.anotelly.android.pdf.PdfFiles
import java.io.File
import kotlinx.coroutines.*

fun Activity.captureUri(file: File): Uri = FileProvider.getUriForFile(this,"$packageName.share",file)

fun Activity.attachCapture(app: AppState) {
    val c = app.capture
    // Pictures handed to other apps and camera files of earlier days are not needed again.
    app.launch { withContext(Dispatchers.IO) { File(cacheDir, "outgoing").listFiles()?.filter { it.isFile && it.lastModified() < System.currentTimeMillis() - 86_400_000L }?.forEach { it.delete() } } }
    c.copyPdf = { from,to,ids ->
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
        PdfAppend.append(PdfFiles.fileFor(this,to),PdfFiles.fileFor(this,from),ids)
    }
    c.encode = { p,settings,jpeg ->
        val bmp = android.graphics.Bitmap.createBitmap(p.data,p.width,p.height,android.graphics.Bitmap.Config.ARGB_8888)
        ImageImport.encode(bmp,jpeg,settings.quality)
    }
    val clip = getSystemService(ClipboardManager::class.java)
    c.writeMarker = { marker -> runCatching { clip.setPrimaryClip(ClipData.newPlainText("Anotelly",marker)) }.onFailure { app.message = "Clipboard unavailable" } }
    c.copyImage = { asset ->
        app.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = File(cacheDir,"outgoing").apply { mkdirs() }
                File.createTempFile("picture-",if (asset.mime == "image/jpeg") ".jpg" else ".png",dir).apply { writeBytes(asset.bytes) }
            }
            clip.setPrimaryClip(ClipData.newUri(contentResolver,"Picture",captureUri(file)))
        }
    }
    // Selection as a picture (selection batch): drawn by the same renderer as the exports.
    c.renderSelection = { r ->
        val bmp = android.graphics.Bitmap.createBitmap(r.widthPx, r.heightPx, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bmp)
            if (r.background == PictureBackground.White) canvas.drawColor(android.graphics.Color.WHITE)
            canvas.translate(-r.area.left * r.scale, -r.area.top * r.scale)
            PageRenderer.draw(canvas, r.page, r.strokes, r.scale, null, r.elements, r.asset, r.scale, paper = r.background == PictureBackground.Paper)
            java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally { bmp.recycle() }
    }
    c.sharePicture = { bytes, name ->
        app.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = File(cacheDir, "outgoing").apply { mkdirs() }
                File.createTempFile("selection-", ".png", dir).apply { writeBytes(bytes) }
            }
            val uri = captureUri(file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(contentResolver, name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share picture"))
        }
    }
    c.savePicture = { bytes, name ->
      // Saving into Pictures needs Android 10; before that the share sheet is the way out.
      if (android.os.Build.VERSION.SDK_INT < 29) c.sharePicture?.invoke(bytes, name)
      else app.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name.removeSuffix(".png") + "-" + System.currentTimeMillis() + ".png")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Anotelly")
                    }
                    val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("No place to save")
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Cannot write")
                }.isSuccess
            }
            app.message = if (ok) "Saved to Pictures/Anotelly" else "Could not save the picture"
        }
    }
    fun receive(data: ClipData?, at: Placement?, release: () -> Unit = {}) {
        val uris = (0 until minOf(33,data?.itemCount ?: 0)).mapNotNull { data?.getItemAt(it)?.uri }
        if (uris.isNotEmpty()) incoming(app,uris,at,release)
        else {
            release()
            if (at != null) app.editor?.pasteContent(at,data?.getItemAt(0)?.text?.toString())
            else app.message = "Drop a picture or PDF file"
        }
    }
    c.readClipboard = { at -> runCatching { receive(clip.primaryClip,at) }.onFailure { app.message = "Clipboard unavailable" } }
    val content = findViewById<android.view.ViewGroup>(android.R.id.content)
    val surface = content.getChildAt(0) ?: window.decorView
    surface.setOnDragListener { view, ev ->
        val position = IntArray(2)
        view.getLocationInWindow(position)
        val point = Offset(ev.x+position[0],ev.y+position[1])-c.origin
        when (ev.action) {
            DragEvent.ACTION_DRAG_LOCATION -> c.hover = point
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> c.hover = null
            DragEvent.ACTION_DROP -> {
                c.hover = null
                runCatching {
                    val grant = requestDragAndDropPermissions(ev)
                    receive(ev.clipData,app.editor?.placement(point)) { grant?.release() }
                }.onFailure { app.message = "Could not read dropped file" }
            }
        }
        true
    }
}

fun Activity.incoming(app: AppState,uris: List<Uri>,at: Placement?,release: () -> Unit = {},ask: Boolean = false) {
    com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(applicationContext)
    fun target(id: String) = PdfFiles.fileFor(applicationContext,id)
    app.capture.receive(uris.map { uri -> {
        val src = ImageImport.snapshot(applicationContext,uri)
        fromFile(app,src,::target)
    } },at,ask,release)
}

private fun fromFile(app: AppState,src: IncomingFile,target: (String) -> File): Incoming {
    val discard: () -> Unit = { src.file.delete() }
    return when(src.type) {
        "pdf" -> Incoming(src.name,sizes={ PdfAppend.inspect(src.file) },
            append={ id,pages -> PdfAppend.append(target(id),src.file,pages) },dispose=discard)
        "anote" -> Incoming(src.name,archive={ app.onStore {
            src.importNotebook(this) { id,bytes -> target(id).writeWhole(bytes) }
        } },dispose=discard)
        else -> Incoming(src.name,picture=PictureSource(src.name) { ImageImport.decode(src,it) },dispose=discard)
    }
}
