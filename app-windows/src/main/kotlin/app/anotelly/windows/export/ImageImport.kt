package app.anotelly.windows.export

import app.anotelly.core.ui.PickedImage
import app.anotelly.windows.pdf.PdfFiles
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO

import app.anotelly.core.storage.IncomingFile
import app.anotelly.core.ui.PictureSettings
import app.anotelly.core.ui.sampleFactor
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import javax.imageio.ImageWriteParam
import javax.imageio.IIOImage

object ImageImport {
    const val MAX_SIDE = 2400
    fun load(file: File, settings: PictureSettings = PictureSettings()): PickedImage {
        val source = file.inputStream().use { IncomingFile.copy(file.name,it,File(System.getProperty("java.io.tmpdir"))) }
        return try { decode(source,settings) } finally { source.file.delete() }
    }

    fun decode(src: IncomingFile, settings: PictureSettings): PickedImage {
        if (src.type == "pdf") {
            val size = PdfFiles.pageSizes(src.file).first()
            val width = (settings.side * size.width/maxOf(size.width,size.height)).toInt().coerceAtLeast(1)
            return encode(PdfFiles.renderPage(src.file,0,width) ?: error("Unreadable PDF"),settings,false)
        }
        require(src.type !in listOf("anote","heif")) { "Unsupported image type on Windows" }
        val data = src.file.readBytes()
        var orientation = 1
        val raw = Data.makeFromBytes(data).use { encoded ->
            Codec.makeFromData(encoded).use { codec ->
                val sample = sampleFactor(codec.width,codec.height,settings.side)
                orientation = codec.encodedOrigin.ordinal
                if (src.type == "webp") {
                    val w = maxOf(1,codec.width/sample)
                    val h = maxOf(1,codec.height/sample)
                    org.jetbrains.skia.Bitmap().use { bmp ->
                        check(bmp.allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(w,h)))
                        codec.readPixels(bmp)
                        BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB).apply {
                            for (y in 0 until h) for (x in 0 until w) setRGB(x,y,bmp.getColor(x,y))
                        }
                    }
                } else ImageIO.createImageInputStream(data.inputStream()).use { stream ->
                    val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: error("Unsupported picture")
                    try {
                        reader.setInput(stream,true,true)
                        reader.addIIOReadWarningListener { _, warning -> error("Damaged image: $warning") }
                        reader.read(0,reader.defaultReadParam.apply { setSourceSubsampling(sample,sample,0,0) })
                    } finally { reader.dispose() }
                }
            }
        }
        return encode(orient(fit(raw,settings.side),orientation),settings,src.type == "jpeg")
    }

    internal fun orient(src: BufferedImage, tag: Int): BufferedImage {
        if (tag !in 2..8) return src
        val w = src.width
        val h = src.height
        val result = BufferedImage(if (tag>=5) h else w,if (tag>=5) w else h,BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) {
            val a = if (tag in 2..3 || tag in 7..8) w-x-1 else x
            val b = if (tag in 3..4 || tag in 6..7) h-y-1 else y
            if (tag>=5) result.setRGB(b,a,src.getRGB(x,y)) else result.setRGB(a,b,src.getRGB(x,y))
        }
        return result
    }

    fun encode(image: BufferedImage, settings: PictureSettings, jpeg: Boolean): PickedImage {
        val scaled = fit(image,settings.side)
        val out = ByteArrayOutputStream()
        if (jpeg) {
            val rgb = BufferedImage(scaled.width,scaled.height,BufferedImage.TYPE_INT_RGB)
            rgb.createGraphics().apply { drawImage(scaled,0,0,null); dispose() }
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            try {
                ImageIO.createImageOutputStream(out).use {
                    writer.output = it
                    val param = writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionQuality = settings.quality / 100f
                    }
                    writer.write(null,IIOImage(rgb,null,null),param)
                }
            } finally { writer.dispose() }
        } else check(ImageIO.write(scaled,"png",out))
        return PickedImage(out.toByteArray(),if (jpeg) "image/jpeg" else "image/png",scaled.width,scaled.height)
    }

    fun fit(src: BufferedImage, max: Int = MAX_SIDE): BufferedImage {
        val side = maxOf(src.width, src.height)
        if (side <= max) return src
        val f = max.toDouble() / side
        val w = (src.width * f).toInt().coerceAtLeast(1)
        val h = (src.height * f).toInt().coerceAtLeast(1)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        return out
    }
}
