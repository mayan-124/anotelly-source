package app.anotelly.windows.app

import app.anotelly.core.storage.writeWhole
import app.anotelly.windows.export.PageImages
import androidx.compose.ui.geometry.Offset
import app.anotelly.core.ui.*
import app.anotelly.core.storage.IncomingFile
import app.anotelly.windows.pdf.PdfAppend
import app.anotelly.windows.pdf.PdfFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.export.ImageImport
import java.awt.*
import java.awt.datatransfer.*
import java.awt.dnd.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.*

private val clip get() = Toolkit.getDefaultToolkit().systemClipboard

private class ImageTransfer(val image: Image) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor) = if (isDataFlavorSupported(flavor)) image else throw UnsupportedFlavorException(flavor)
}

internal fun WindowsActions.attachCapture(frame: Frame): () -> Unit {
    val c = app.capture
    c.pickSeveral = {
        val dialog = FileDialog(frame,"Choose pictures",FileDialog.LOAD)
        dialog.isMultipleMode = true
        dialog.file = "*.png;*.jpg;*.jpeg;*.bmp;*.gif;*.webp"
        dialog.isVisible = true
        if (dialog.files.isNotEmpty()) incoming(dialog.files.toList(),app.editor?.placement())
        dialog.dispose()
    }
    app.sound.devices = WindowsSound
    app.study.saveCalendar = { name, text ->
        dialogs.save("Save calendar file", name, "ics")?.let { f -> runCatching { f.writeText(text) }.onSuccess { app.message = "Saved ${f.name}" }.onFailure { app.message = "The file could not be written." } }
    }
    c.saveSound = { e, r ->
        dialogs.save("Save sound", Exporter.safeName(r.title), "wav")?.let { f ->
            c.run("Saving sound") { withContext(Dispatchers.IO) { f.outputStream().buffered() }.use { out -> app.sound.export(e, r) { out.write(it) } }; app.message = "Saved ${f.name}" }
        }
    }
    c.pickPdf = { FileDialogs(frame).open("Add PDF pages","pdf")?.let { incoming(listOf(it),app.editor?.placement()) } }
    c.copyPdf = { from,to,ids -> PdfAppend.append(files.pdfFor(to),files.pdfFor(from),ids) }
    c.encode = { p,settings,jpeg ->
        val bmp = BufferedImage(p.width,p.height,BufferedImage.TYPE_INT_ARGB)
        bmp.setRGB(0,0,p.width,p.height,p.data,0,p.width)
        ImageImport.encode(bmp,settings,jpeg)
    }
    c.writeMarker = { text -> runCatching { clip.setContents(StringSelection(text),null) }.onFailure { app.message = "Clipboard busy" } }
    c.copyImage = { asset ->
        app.launch {
            val img = withContext(Dispatchers.IO) { ImageIO.read(asset.bytes.inputStream()) }
            clip.setContents(ImageTransfer(img),null)
        }
    }
    // Selection as a picture (selection batch): drawn by the same renderer as the PNG export.
    c.renderSelection = { r ->
        val (curve, strength) = pressure()
        val img = BufferedImage(r.widthPx, r.heightPx, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            if (r.background == PictureBackground.White) { g.color = Color.WHITE; g.fillRect(0, 0, r.widthPx, r.heightPx) }
            g.translate(-r.area.left * r.scale.toDouble(), -r.area.top * r.scale.toDouble())
            PageImages.draw(g, r.page, r.strokes, r.scale, null, curve, strength, r.elements, r.asset, paper = r.background == PictureBackground.Paper)
        } finally { g.dispose() }
        java.io.ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }
    c.savePicture = { bytes, name ->
        dialogs.save("Save picture", name.removeSuffix(".png"), "png")?.let { f ->
            runCatching { f.writeBytes(bytes) }.onSuccess { app.message = "Saved ${f.name}" }.onFailure { app.message = "Could not save the picture" }
        }
    }
    // Windows has no share sheet: the picture is put in a temporary folder and shown in Explorer, as the exports do.
    c.sharePicture = { bytes, name ->
        runCatching {
            val folder = java.nio.file.Files.createTempDirectory("anotelly-output-").toFile()
            val file = File(folder, name)
            file.writeBytes(bytes)
            folder.deleteOnExit(); file.deleteOnExit()
            Desktop.getDesktop().browseFileDirectory(file)
            app.message = "Select the picture in Explorer and choose Share. The temporary copy expires on exit."
        }.onFailure { app.message = "Could not prepare the picture" }
    }
    fun receive(data: Transferable, at: Placement?, drop: Boolean) {
        when {
            data.isDataFlavorSupported(DataFlavor.javaFileListFlavor) -> {
                val files = (data.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
                incoming(files,at)
            }
            data.isDataFlavorSupported(DataFlavor.imageFlavor) -> {
                val img = data.getTransferData(DataFlavor.imageFlavor) as Image
                c.run("Reading clipboard") {
                    pictures(listOf(PictureSource("Clipboard") { settings ->
                        val w = img.getWidth(null)
                        val h = img.getHeight(null)
                        sampleFactor(w,h,settings.side)
                        val ratio = minOf(1f,settings.side.toFloat()/maxOf(w,h))
                        val bmp = BufferedImage(maxOf(1,(w*ratio).toInt()),maxOf(1,(h*ratio).toInt()),BufferedImage.TYPE_INT_ARGB)
                        bmp.createGraphics().apply { drawImage(img,0,0,bmp.width,bmp.height,null); dispose() }
                        ImageImport.encode(bmp,settings,false)
                    }),at)
                }
            }
            !drop && at != null && data.isDataFlavorSupported(DataFlavor.stringFlavor) ->
                app.editor?.pasteContent(at,data.getTransferData(DataFlavor.stringFlavor) as String)
            else -> app.message = "Save the picture or PDF first, then drop the file."
        }
    }
    c.readClipboard = { at -> runCatching { receive(clip.getContents(null),at,false) }.onFailure { app.message = "Clipboard unavailable" } }
    // Compose owns the child canvas and can install its own drop target. Register on the
    // native rendering surface so AWT dispatches Explorer drops to the notebook.
    fun surface(parent: Container): Component? {
        for (child in parent.components) {
            if (child is Canvas) return child
            if (child is Container) surface(child)?.let { return it }
        }
        return null
    }
    val component = surface(frame) ?: frame.components.firstOrNull() ?: frame
    val old = component.dropTarget
    fun point(p: Point): Offset {
        val q = javax.swing.SwingUtilities.convertPoint(component,p,frame)
        val scale = frame.graphicsConfiguration.defaultTransform.scaleX.toFloat()
        return Offset((q.x-frame.insets.left)*scale,(q.y-frame.insets.top)*scale)-c.origin
    }
    DropTarget(component,DnDConstants.ACTION_COPY,object : DropTargetAdapter() {
        override fun dragOver(e: DropTargetDragEvent) { e.acceptDrag(DnDConstants.ACTION_COPY); c.hover = point(e.location) }
        override fun dragExit(e: DropTargetEvent) { c.hover = null }
        override fun drop(e: DropTargetDropEvent) {
            c.hover = null
            e.acceptDrop(DnDConstants.ACTION_COPY)
            val result = runCatching { receive(e.transferable,app.editor?.placement(point(e.location)),true) }
            result.onFailure { app.message = "Cannot read dropped file" }
            e.dropComplete(result.isSuccess)
        }
    },true)
    return { component.dropTarget = old }
}

internal fun WindowsActions.incoming(paths: List<File>,at: Placement?, ask: Boolean = false) {
    app.capture.receive(paths.map { f -> {
        require(f.isFile && f.extension.lowercase() in IncomingFile.extensions) { "Unsupported file: "+f.name }
        val src = try { f.inputStream().use { IncomingFile.copy(f.name,it,File(System.getProperty("java.io.tmpdir"))) } }
        catch (e: Exception) { throw java.io.IOException(f.name+": "+e.message,e) }
        fromFile(app,src,files::pdfFor)
    } },at,ask)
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
