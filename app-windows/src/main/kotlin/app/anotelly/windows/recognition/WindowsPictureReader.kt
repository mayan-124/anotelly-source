package app.anotelly.windows.recognition

import app.anotelly.core.model.Rect
import app.anotelly.core.storage.CachedWord
import app.anotelly.core.ui.PictureReader
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.concurrent.Executors
import javax.imageio.ImageIO

/** The text reader built into Windows (Windows.Media.Ocr), called through COM with JNA. Nothing leaves the PC. */
class WindowsPictureReader : PictureReader {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-picture-text").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val com by lazy { NativeLibrary.getInstance("combase").also { it.getFunction("RoInitialize").invokeInt(arrayOf<Any?>(1)) } }
    private var engine: Pointer? = null

    override suspend fun read(picture: ByteArray): List<CachedWord> = withContext(thread) {
        val source = ImageIO.read(picture.inputStream()) ?: return@withContext emptyList()
        // Small print is read better a little larger.
        val k = (2000f / maxOf(source.width, source.height)).coerceIn(.2f, 2f)
        val img = BufferedImage(maxOf(1, (source.width * k).toInt()), maxOf(1, (source.height * k).toInt()), BufferedImage.TYPE_BYTE_GRAY)
        img.createGraphics().run { color = java.awt.Color.WHITE; fillRect(0, 0, img.width, img.height); setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); drawImage(source, 0, 0, img.width, img.height, null); dispose() }
        val grey = (img.raster.dataBuffer as java.awt.image.DataBufferByte).data
        val reader = engine ?: factory("Windows.Media.Ocr.OcrEngine", "5bffa85a-3384-3540-9940-699120d428a8").own { it.out(10) }?.also { engine = it }
            ?: error("Windows has no text reader for your languages. Add one in Settings, Time and language.")
        val buffer = factory("Windows.Storage.Streams.Buffer", "71af914d-c10f-484b-bc50-14bc623b3a27").own { it.out(6, grey.size) }!!
        val bitmap = buffer.own { b ->
            b.query("905a0fef-bc53-11df-8c49-001e4fc686da").own { access -> access.out(3)!!.write(0, grey, 0, grey.size) }
            b.check(8, grey.size)
            // 62 is one grey byte for each dot.
            factory("Windows.Graphics.Imaging.SoftwareBitmap", "df0385db-672f-4a9d-806e-c2442f343e86").own { it.out(9, b, 62, img.width, img.height) }!!
        }
        bitmap.own { bmp ->
            reader.out(6, bmp)!!.own { work ->
                work.query("00000036-0000-0000-c000-000000000046").own { info ->
                    val status = IntByReference()
                    while (true) { info.check(7, status); if (status.value != 0) break; currentCoroutineContext().ensureActive(); delay(8) }
                    if (status.value != 1) error("Windows could not read this picture.")
                }
                work.out(8)!!.own { result -> words(result, img.width.toFloat(), img.height.toFloat()) }
            }
        }
    }

    private suspend fun words(result: Pointer, w: Float, h: Float): List<CachedWord> {
        val out = ArrayList<CachedWord>()
        result.out(6)!!.own { lines -> for (i in 0 until lines.size()) lines.out(6, i)!!.own { line ->
            line.out(6)!!.own { words -> for (j in 0 until words.size()) words.out(6, j)!!.own { word ->
                val box = Memory(16); word.check(6, box)
                val x = box.getFloat(0); val y = box.getFloat(4)
                val text = word.out(7).let { s -> string(s) }
                if (text.isNotBlank()) out += CachedWord(text, emptyList(), Rect((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f), ((x + box.getFloat(8)) / w).coerceIn(0f, 1f), ((y + box.getFloat(12)) / h).coerceIn(0f, 1f)))
            } }
        } }
        return out
    }

    private fun factory(name: String, iid: String): Pointer {
        val text = Memory((name.length + 1) * 2L).apply { setWideString(0, name) }
        val s = PointerByReference(); val out = PointerByReference()
        ok(com.getFunction("WindowsCreateString").invokeInt(arrayOf(text, name.length, s)))
        try { ok(com.getFunction("RoGetActivationFactory").invokeInt(arrayOf(s.value, guid(iid), out))) } finally { com.getFunction("WindowsDeleteString").invokeInt(arrayOf(s.value)) }
        return out.value
    }
    private fun string(s: Pointer?): String {
        if (s == null) return ""
        val n = IntByReference()
        val p = com.getFunction("WindowsGetStringRawBuffer").invokePointer(arrayOf(s, n))
        return String(p.getCharArray(0, n.value)).also { com.getFunction("WindowsDeleteString").invokeInt(arrayOf(s)) }
    }

    // A COM object is a pointer to a table of functions; each call names its place in that table.
    private fun Pointer.call(at: Int, vararg args: Any?): Int = Function.getFunction(getPointer(0).getPointer(at * 8L)).invokeInt(arrayOf<Any?>(this, *args))
    private fun Pointer.check(at: Int, vararg args: Any?) = ok(call(at, *args))
    private fun Pointer.out(at: Int, vararg args: Any?): Pointer? = PointerByReference().also { check(at, *args, it) }.value
    private fun Pointer.query(iid: String): Pointer = out(0, guid(iid))!!
    private fun Pointer.size(): Int = IntByReference().also { check(7, it) }.value
    private inline fun <T> Pointer.own(use: (Pointer) -> T): T = try { use(this) } finally { call(2) }
    private fun ok(hr: Int) { if (hr < 0) error("Windows text reader failed (0x${Integer.toHexString(hr)})") }
    private fun guid(text: String) = Memory(16).apply {
        val h = text.replace("-", "")
        val b = ByteArray(16) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        for ((i, j) in listOf(3, 2, 1, 0, 5, 4, 7, 6, 8, 9, 10, 11, 12, 13, 14, 15).withIndex()) setByte(i.toLong(), b[j])
    }
}
