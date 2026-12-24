package app.anotelly.windows.spike

import app.anotelly.core.ink.stamp.DabBuffer
import app.anotelly.core.ink.stamp.DabRaster
import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.ink.stamp.StampStyle
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.export.PageImages
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test

/**
 * Close-up images of the stamp presets (for tuning by eye and for the docs) and a CPU
 * micro-benchmark. Runs only with BRUSHSPIKE_SHOW=<output folder>. Strokes go through
 * [StampStrokes], exactly as the app draws them.
 */
class StampShowcase {
    /** x, y, pressure, tilt, timeMs. */
    private class S(val x: Float, val y: Float, val p: Float, val t: Float, val ms: Float)

    private fun ramp(x0: Float, y0: Float) = List(121) { i -> S(x0 + i, y0 + 4f * sin(i / 19f), i / 120f, 0f, i * 8f) }
    private fun speedWave(x0: Float, y0: Float): List<S> {
        var ms = 0f
        return List(121) { i -> ms += if (i < 60) 8f else 0.8f; S(x0 + i, y0 + 8f * sin(i / 9f), 0.6f, 0f, ms) }
    }
    private fun tilt(x0: Float, y0: Float) = List(121) { i -> S(x0 + i, y0, 0.6f, i / 120f * 1.3f, i * 8f) }
    private fun cross(x0: Float, y0: Float) =
        listOf(List(121) { i -> S(x0 + i, y0 - 8f + i * 0.13f, 0.6f, 0f, i * 8f) }, List(121) { i -> S(x0 + i, y0 + 8f - i * 0.13f, 0.6f, 0f, i * 8f) })
    /** A handwriting-like loop chain with natural pressure. */
    private fun loops(x0: Float, y0: Float) = List(220) { i ->
        val u = i / 219f
        S(x0 + u * 115f + 7f * cos(u * 31f), y0 - 9f * sin(u * 31f) * (0.6f + 0.4f * sin(u * 3f)), 0.35f + 0.5f * (0.5f + 0.5f * sin(u * 31f)), 0.3f, i * 6f)
    }

    private fun stroke(id: String, brushId: String, s: List<S>, seed: Long): Stroke {
        val b = StrokePoints.Builder()
        for (q in s) b.add(q.x, q.y, q.p, q.t, 0.6f, q.ms.toInt())
        val p = StampPresets.latest(brushId)
        return Stroke(id, BrushSpec(brushId, 0xFF000000.toInt() or COLORS[BrushIds.STAMP_ALL.indexOf(brushId)], p.size, stamp = StampSpec(p.label, p.version, seed)), b.build())
    }

    @Test
    fun showcase() {
        val dir = File(System.getenv("BRUSHSPIKE_SHOW") ?: return).apply { mkdirs() }
        val scale = 2.5f
        val rowH = 52f; val colW = 135f; val left = 92f
        val img = BufferedImage(((left + colW * 5) * scale).toInt(), ((rowH * 6 + 20f) * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color.WHITE; g.fillRect(0, 0, img.width, img.height)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.color = Color(0x55, 0x55, 0x55); g.font = Font("Segoe UI", Font.PLAIN, 22)
        listOf("pressure 0 → 1", "slow → fast", "tilt 0° → 75°", "overlap", "writing").forEachIndexed { c, h ->
            g.drawString(h, ((left + c * colW + 10f) * scale).toInt(), (14f * scale).toInt())
        }
        val page = g.transform
        for ((k, id) in BrushIds.STAMP_ALL.withIndex()) {
            val y0 = 20f + rowH * k + rowH / 2f
            g.transform = page
            g.color = Color(0x55, 0x55, 0x55)
            g.drawString(StampPresets.latest(id).label, 8, (y0 * scale).toInt())
            val strokes = listOf(ramp(left + 8f, y0), speedWave(left + colW + 8f, y0), tilt(left + 2 * colW + 8f, y0)) +
                cross(left + 3 * colW + 8f, y0) + listOf(loops(left + 4 * colW + 10f, y0))
            g.scale(scale.toDouble(), scale.toDouble())
            strokes.forEachIndexed { i, s -> PageImages.drawStamp(g, stroke("s$k$i", id, s, 7L + i), scale) }
        }
        g.transform = page
        ImageIO.write(img, "png", File(dir, "stamp-presets.png"))

        // Zoom: the same strokes at 100, 300 and 800 % (fit scale 2 px per pt), crops of equal pixel size.
        val zoomIds = listOf(BrushIds.STAMP_PENCIL, BrushIds.STAMP_CHALK, BrushIds.STAMP_PAINT, BrushIds.STAMP_INKWASH)
        val zoom = BufferedImage(1200, 30 + 300 * zoomIds.size, BufferedImage.TYPE_INT_RGB)
        val zg = zoom.createGraphics(); zg.color = Color.WHITE; zg.fillRect(0, 0, zoom.width, zoom.height)
        zg.color = Color(0x55, 0x55, 0x55); zg.font = Font("Segoe UI", Font.PLAIN, 18)
        for ((r, id) in zoomIds.withIndex()) for ((c, zf) in listOf(1f, 3f, 8f).withIndex()) {
            val z = zf * 2f
            val tile = BufferedImage(390, 290, BufferedImage.TYPE_INT_RGB)
            val tg = tile.createGraphics(); tg.color = Color.WHITE; tg.fillRect(0, 0, tile.width, tile.height)
            val cx = 60f; val cy = 30f
            tg.translate(tile.width / 2.0, tile.height / 2.0); tg.scale(z.toDouble(), z.toDouble()); tg.translate(-cx.toDouble(), -cy.toDouble())
            PageImages.drawStamp(tg, stroke("z$r", id, ramp(0f, 30f), 3), z)
            zg.drawImage(tile, c * 400, 30 + r * 300, null)
            if (r == 0) zg.drawString("zoom ${(zf * 100).toInt()} %", c * 400 + 8, 20)
        }
        ImageIO.write(zoom, "png", File(dir, "stamp-zoom.png"))
    }

    @Test
    fun bench() {
        val dir = System.getenv("BRUSHSPIKE_SHOW") ?: return
        val out = StringBuilder()
        run {
            val s = ramp(0f, 0f)
            val st = stroke("b", BrushIds.STAMP_ROUND, s, 1)
            repeat(200) { StampStrokes.prepare(st) }
            val t0 = System.nanoTime(); var n = 0
            repeat(2000) { n += StampStrokes.prepare(st).dabs.size }
            val ns = (System.nanoTime() - t0).toDouble()
            out.appendLine("emitter: %.0f ns per sample, %.0f ns per dab".format(ns / (2000 * s.size), ns / n))
        }
        for (id in BrushIds.STAMP_ALL) for (rPx in listOf(2f, 6f, 15f, 40f)) {
            val style = StampStyle(StampPresets.latest(id))
            val d = DabBuffer()
            for (i in 0 until 400) d.add(100f + i * 0.5f, 100f, rPx, i * 0.1f, 1f, 0.4f, style.preset.grain, i * 0.5f)
            val r = DabRaster(512, 256)
            repeat(20) { r.stamp(d, 0, d.size, style, 1f, 0f, 0f) }
            val t0 = System.nanoTime()
            repeat(50) { r.stamp(d, 0, d.size, style, 1f, 0f, 0f) }
            val per = (System.nanoTime() - t0) / (50.0 * d.size)
            out.appendLine("cpu raster $id radius ${rPx.toInt()} px: %.2f µs per dab".format(per / 1000))
        }
        println(out)
        File(dir, "bench.txt").writeText(out.toString())
    }

    companion object {
        private val COLORS = intArrayOf(0x2B2B2B, 0x1E3A8A, 0x263238, 0x0F6B4A, 0x8A3B12, 0x6A1B9A)
    }
}
