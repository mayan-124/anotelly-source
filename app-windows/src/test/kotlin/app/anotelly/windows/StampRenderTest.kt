package app.anotelly.windows

import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.ink.stamp.StampStyle
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.canvas.StampCache
import app.anotelly.windows.canvas.StampLiveLayer
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.export.PageImages
import app.anotelly.windows.pdf.PdfFiles
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stamp strokes on Windows: exports match the shared rasteriser, the live layer matches the dry one. */
class StampRenderTest {
    private val dir: File = Files.createTempDirectory("anotelly-stamp").toFile()

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun stroke(id: String, brushId: String, y: Float, color: Int = 0xFF1E3A8A.toInt()): Stroke {
        val b = StrokePoints.Builder()
        for (i in 0..140) b.add(40f + i * 1.6f, y + 10f * sin(i / 20f), 0.2f + 0.7f * sin(i / 140f * 3.14f), 0.3f, 0.5f, i * 6)
        val p = StampPresets.latest(brushId)
        return Stroke(id, BrushSpec(brushId, color, p.size, stamp = StampSpec(p.label, p.version, StampSeed.fromId(id))), b.build())
    }

    private val page = PageInfo("p", Template.Blank, 400f, 300f)
    private val strokes = BrushIds.STAMP_ALL.mapIndexed { k, id -> stroke("s$k", id, 30f + k * 42f) }

    /** The strokes painted over white with [StampStrokes.rasterize] at [scale], premultiplied source-over. */
    private fun expected(scale: Float, w: Int, h: Int): BufferedImage {
        val rgb = IntArray(w * h) { 0xFFFFFF }
        for (s in strokes) {
            val px = StampStrokes.rasterize(StampStrokes.prepare(s), scale)!!
            for (y in 0 until px.height) for (x in 0 until px.width) {
                val gx = px.left + x; val gy = px.top + y
                if (gx !in 0 until w || gy !in 0 until h) continue
                val c = px.argb[y * px.width + x]
                val a = (c ushr 24) / 255f
                if (a == 0f) continue
                val d = rgb[gy * w + gx]
                fun ch(sh: Int) = (((c shr sh) and 0xFF) + ((d shr sh) and 0xFF) * (1f - a) + 0.5f).toInt().coerceIn(0, 255)
                rgb[gy * w + gx] = (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, w, h, rgb, 0, w) }
    }

    private fun diff(a: BufferedImage, b: BufferedImage): Pair<Int, Double> {
        var max = 0; var sum = 0.0
        for (y in 0 until minOf(a.height, b.height)) for (x in 0 until minOf(a.width, b.width)) {
            val p = a.getRGB(x, y); val q = b.getRGB(x, y)
            for (sh in listOf(0, 8, 16)) {
                val d = abs(((p shr sh) and 0xFF) - ((q shr sh) and 0xFF))
                if (d > max) max = d
                sum += d
            }
        }
        return max to sum / (a.width * a.height * 3)
    }

    @Test
    fun pngExportIsTheSharedRaster() {
        val scale = 2f
        val png = PageImages.render(page, strokes, (page.width * scale).toInt(), null)
        val (max, mean) = diff(png, expected(scale, png.width, png.height))
        assertTrue(max <= 3, "max channel difference $max (mean %.3f)".format(mean))
        // And it has ink where each brush was drawn.
        for (s in strokes) {
            val y = (s.points.y(70) * scale).toInt(); val x = (s.points.x(70) * scale).toInt()
            var dark = 0
            for (dy in -6..6) if ((png.getRGB(x, y + dy) and 0xFF) < 230) dark++
            assertTrue(dark > 0, "${s.brush.brushId} has ink in the PNG")
        }
    }

    @Test
    fun pdfExportCarriesEachStampStrokeAndLooksTheSame() {
        val state = NotebookState(NotebookMeta("nb", "Stamps", 1, 1))
        state.apply(Operation.AddPage(page, 0))
        for (s in strokes) state.apply(Operation.AddStroke("p", s))
        val out = File(dir, "stamps.pdf")
        Exporter.exportPdf(AppFiles(File(dir, "home")), state, out)
        PdfFiles.open(out).use { doc ->
            val res = doc.getPage(0).resources
            assertEquals(strokes.size, res.xObjectNames.count { res.isImageXObject(it) })
            val w = (page.width * 2f).toInt()
            val pdf = PdfFiles.render(doc, org.apache.pdfbox.rendering.PDFRenderer(doc), 0, w)
            val png = PageImages.render(page, strokes, w, null)
            // The PDF holds 300 dpi images resampled by the PDF renderer: the same strokes, small resampling differences.
            val (_, mean) = diff(pdf, png)
            assertTrue(mean < 2.0, "mean channel difference %.3f".format(mean))
        }
    }

    @Test
    fun theLiveLayerHandsOverTheDryPixels() {
        // On the pixel grid: the same pixels.
        val (live, dry) = liveAndDry(30f, 15f)
        var max = 0
        for (y in 0 until live.height) for (x in 0 until live.width) {
            val gx = live.left + x - dry.left; val gy = live.top + y - dry.top
            val a = live.argb[y * live.width + x] ushr 24
            val b = if (gx in 0 until dry.width && gy in 0 until dry.height) dry.argb[gy * dry.width + gx] ushr 24 else 0
            max = maxOf(max, abs(a - b))
        }
        assertTrue(max <= 2, "alpha differs by up to $max")
        // Off the grid (the page origin is rarely on a whole pixel): the same ink, placed with its sub-pixel offset.
        val (l2, d2) = liveAndDry(31.4f, 17.8f)
        // The dry image has a pixel of margin; the live crop is the inked area only.
        assertTrue(StampCache.contains(d2.pageRect, l2.pageRect), "${l2.pageRect} inside ${d2.pageRect}")
        val liveInk = l2.argb.sumOf { (it ushr 24).toLong() }
        val dryInk = d2.argb.sumOf { (it ushr 24).toLong() }
        assertTrue(abs(liveInk - dryInk).toDouble() / dryInk < 0.03, "ink live $liveInk dry $dryInk")
    }

    /** A chalk stroke stamped into the live layer in batches (as frames do) at page origin [ox], [oy], and the dry render. */
    private fun liveAndDry(ox: Float, oy: Float): Pair<StampStrokes.Pixels, StampStrokes.Pixels> {
        val s = stroke("live", BrushIds.STAMP_CHALK, 60f, 0xFF8A3B12.toInt())
        val scale = 2.5f
        val layer = StampLiveLayer()
        layer.ensure(1200, 500)
        val preset = StampStrokes.preset(s.brush)
        val e = StampStrokes.emitter(s.brush, s.brush.stamp!!.seed, preset)
        val style = StampStyle(preset)
        var drawn = 0
        val p = s.points
        for (i in 0 until p.size) {
            e.add(p.x(i), p.y(i), p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i).toLong())
            if (i % 7 == 0 || i == p.size - 1) { layer.stamp(e.dabs, drawn, e.dabs.size, style, scale, -ox / scale, -oy / scale); drawn = e.dabs.size }
        }
        val live = layer.crop(s.brush.colorArgb, preset.opacity, scale, ox, oy)!!
        layer.release()
        return live to StampStrokes.rasterize(StampStrokes.prepare(s), scale)!!
    }

    @Test
    fun zoomBucketsAreSqrt2Steps() {
        assertEquals(1f, StampCache.bucket(1f), 1e-4f)
        assertEquals(1.4142135f, StampCache.bucket(1.2f), 1e-4f)
        assertEquals(2f, StampCache.bucket(1.5f), 1e-4f)
        for (s in listOf(0.3f, 0.77f, 1.9f, 5.5f, 16f)) {
            val b = StampCache.bucket(s)
            assertTrue(b >= s * 0.999f && b <= s * 1.4143f, "$s -> $b")
        }
    }
}
