package app.anotelly.android

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.anotelly.core.storage.IncomingFile
import app.anotelly.core.ui.*
import java.io.ByteArrayOutputStream

object ImageImport {
    fun snapshot(context: Context, uri: Uri): IncomingFile {
        require(uri.scheme == "content") { "Only shared content is supported" }
        val resolver = context.contentResolver
        val name = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Shared file"
        return try {
            resolver.openInputStream(uri)?.use { IncomingFile.copy(name,it,context.cacheDir,resolver.getType(uri)) }
                ?: error("No read permission")
        } catch (e: Exception) { throw java.io.IOException("$name: "+e.message,e) }
    }

    fun load(context: Context, uri: Uri, settings: PictureSettings = PictureSettings()): PickedImage {
        val src = snapshot(context,uri)
        return try { decode(src,settings) } finally { src.file.delete() }
    }

    fun decode(src: IncomingFile, settings: PictureSettings): PickedImage {
        if (src.type == "pdf") {
            ParcelFileDescriptor.open(src.file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    r.openPage(0).use { page ->
                        val scale = settings.side.toFloat()/maxOf(page.width,page.height)
                        val bmp = Bitmap.createBitmap(maxOf(1,(page.width*scale).toInt()),maxOf(1,(page.height*scale).toInt()),Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return encode(bmp,false,settings.quality)
                    }
                }
            }
        }
        require(src.type != "anote") { "Choose a picture or PDF" }
        if (android.os.Build.VERSION.SDK_INT >= 28 && src.type != "bmp") {
            // ImageDecoder honours mirrored EXIF orientations and rejects incomplete frames by default.
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(src.file)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                sampleFactor(w,h,settings.side)
                val factor = minOf(1f,settings.side.toFloat()/maxOf(w,h))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setTargetSize(maxOf(1,(w*factor).toInt()),maxOf(1,(h*factor).toInt()))
            }
            return encode(bmp,src.type in listOf("jpeg","heif") && !bmp.hasAlpha(),settings.quality)
        }
        val file = src.file.path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file,bounds)
        val sample = sampleFactor(bounds.outWidth,bounds.outHeight,settings.side)
        val tag = runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION,1) }.getOrDefault(1)
        val raw = BitmapFactory.decodeFile(file,BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Unsupported or damaged picture")
        val scale = minOf(1f,settings.side.toFloat()/maxOf(raw.width,raw.height))
        val matrix = Matrix().apply {
            setScale(scale,scale)
            postRotate(when (tag) { 3,4 -> 180f; 5,8 -> -90f; 6,7 -> 90f; else -> 0f })
            if (tag == 2 || tag == 4 || tag == 5 || tag == 7) postScale(if (tag >= 5) 1f else -1f,if (tag >= 5) -1f else 1f)
        }
        val bmp = Bitmap.createBitmap(raw,0,0,raw.width,raw.height,matrix,true)
        if (bmp !== raw) raw.recycle()
        return encode(bmp,src.type in listOf("jpeg","heif") && !bmp.hasAlpha(),settings.quality)
    }

    fun encode(bmp: Bitmap,jpeg: Boolean,quality: Int): PickedImage = try {
        val out = ByteArrayOutputStream()
        check(bmp.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG,quality,out))
        PickedImage(out.toByteArray(),if (jpeg) "image/jpeg" else "image/png",bmp.width,bmp.height)
    } finally { bmp.recycle() }
}
