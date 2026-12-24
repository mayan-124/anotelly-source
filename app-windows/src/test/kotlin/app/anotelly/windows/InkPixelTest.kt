package app.anotelly.windows

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Rect
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.ui.InkCulling
import app.anotelly.core.ui.SettledPages
import app.anotelly.windows.canvas.StampCache
import app.anotelly.windows.canvas.StrokePaths
import app.anotelly.windows.canvas.drawInk
import app.anotelly.windows.canvas.drawPageInk
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pixel tests for the big-notebook drawing paths: what a frame draws after culling, and what a settled-page
 * picture shows, must be the pixels of drawing every stroke, at several zooms and page sizes.
 */
class InkPixelTest {
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private val skia = androidx.compose.ui.platform.registerSkikoComposeImplementation()

    private fun wavy(id: String, x: Float, y: Float, brush: BrushSpec): Stroke {
        val b = StrokePoints.Builder()
        for (i in 0..40) b.add(x + i * 3f, y + 14f * sin(i / 5f), 0.3f + 0.6f * sin(i / 40f * 3.14f), 0.3f, 0.5f, i * 6)
        return Stroke(id, brush, b.build())
    }

    private fun page(w: Float, h: Float): List<Stroke> {
        val pen = BrushSpec(BrushIds.FOUNTAIN, 0xFF1E3A8A.toInt(), 3f)
        val chalk = BrushIds.STAMP_ALL.first().let { id ->
            val p = StampPresets.latest(id)
            fun spec(k: Int) = BrushSpec(id, 0xFF8A3B12.toInt(), p.size, stamp = StampSpec(p.label, p.version, StampSeed.fromId("c$k")))
            spec(0)
        }
        val out = ArrayList<Stroke>()
        var k = 0
        var y = 20f
        while (y < h - 20f) {
            var x = 10f
            while (x < w - 140f) { out += wavy("s$k", x, y, if (k % 4 == 3) chalk.copy(stamp = chalk.stamp!!.copy(seed = StampSeed.fromId("s$k"))) else pen); k++; x += 150f }
            y += 40f
        }
        return out
    }

    private fun render(w: Int, h: Int, draw: DrawScope.() -> Unit): ImageBitmap {
        val img = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) { drawRect(Color.White); draw() }
        return img
    }

    private fun worst(a: ImageBitmap, b: ImageBitmap): Int {
        val pa = a.toPixelMap(); val pb = b.toPixelMap()
        var m = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val c = pa[x, y]; val d = pb[x, y]
            m = maxOf(m, (abs(c.red - d.red) * 255).toInt(), (abs(c.green - d.green) * 255).toInt(), (abs(c.blue - d.blue) * 255).toInt())
        }
        return m
    }

    private val none: (String) -> Boolean = { false }

    /** Draws the page with its corner at ([left], [top]) px, culled to the screen when [cull], else every stroke. */
    private fun screen(strokes: List<Stroke>, pageW: Float, pageH: Float, scale: Float, left: Float, top: Float, cull: Boolean): ImageBitmap {
        val stamps = StampCache(syncOnly = true) {}
        val paths = StrokePaths()
        val visible = InkCulling.onScreen(left, top, scale, VIEW_W, VIEW_H).let { Rect(maxOf(0f, it.left), maxOf(0f, it.top), minOf(pageW, it.right), minOf(pageH, it.bottom)) }
        return render(VIEW_W.toInt(), VIEW_H.toInt()) {
            withTransform({ translate(left, top); scale(scale, scale, Offset.Zero) }) {
                stamps.beginFrame()
                drawInk(none, strokes, visible, if (cull) visible else null, scale, paths, stamps)
            }
        }.also { stamps.close() }
    }

    @Test
    fun aCulledFrameHasTheSamePixelsAsDrawingEveryStroke() {
        for ((pageW, pageH) in listOf(420f to 594f, 595f to 842f, 2000f to 3000f)) {
            val strokes = page(pageW, pageH)
            for (scale in listOf(0.5f, 1f, 2.5f, 6f)) for ((left, top) in listOf(0f to 0f, -300f to -500f, 40f to -90f)) {
                val culled = screen(strokes, pageW, pageH, scale, left, top, cull = true)
                val all = screen(strokes, pageW, pageH, scale, left, top, cull = false)
                val w = worst(culled, all)
                assertTrue(w <= 1, "page ${pageW}x$pageH at $scale, corner ($left, $top): pixels differ by up to $w")
            }
        }
    }

    @Test
    fun aSettledPagePictureShowsTheSamePixelsAsDrawingThePage() {
        for ((pageW, pageH) in listOf(420f to 594f, 595f to 842f)) {
            val strokes = page(pageW, pageH)
            for (scale in listOf(0.75f, 1f, 1.6f)) {
                val live = screen(strokes, pageW, pageH, scale, 0f, 0f, cull = true)
                // The picture as the canvas makes it: the whole page into a bitmap at this zoom, then drawn at the page's corner.
                val stamps = StampCache(syncOnly = true) {}
                val paths = StrokePaths()
                val whole = Rect(0f, 0f, pageW, pageH)
                val picture = render((pageW * scale).toInt().coerceAtLeast(1), (pageH * scale).toInt().coerceAtLeast(1)) {
                    drawRect(Color.Transparent)
                    withTransform({ scale(scale, scale, Offset.Zero) }) { stamps.beginFrame(); drawInk(none, strokes, whole, null, scale, paths, stamps) }
                }
                stamps.close()
                val viaPicture = render(VIEW_W.toInt(), VIEW_H.toInt()) { drawImage(picture) }
                // Picture pixels are those of the live page, to the rounding of the picture's size (a pixel at the far edge).
                val w = worstInside(live, viaPicture, (pageW * scale).toInt() - 2, (pageH * scale).toInt() - 2)
                assertTrue(w <= 2, "page ${pageW}x$pageH at $scale: picture differs from the live page by up to $w")
            }
        }
    }

    /** One page on a screen, drawn frame by frame through the canvas's own code. */
    private inner class Screen(val w: Int, val h: Int, val pageW: Float, val pageH: Float, val s: Float, syncStamps: Boolean = true) {
        var clock = 0L; var painted = 0; val stamps = StampCache(syncOnly = syncStamps) {}; val paths = StrokePaths(); val freed = ArrayList<ImageBitmap>()
        val pictures = SettledPages<ImageBitmap>(now = { clock }) { freed += it; it.asSkiaBitmap().close() }
        fun frame(strokes: List<Stroke>, scale: Float = s, busy: Boolean = false, left: Float = 0f, top: Float = 0f): ImageBitmap {
            pictures.beginFrame(scale)
            return render(w, h) { clipRect(left, top, left + pageW * scale, top + pageH * scale) { drawPageInk(pictures, "p", strokes, left, top, pageW, pageH, scale, paths, stamps, busy) } }
        }
        fun live(strokes: List<Stroke>, scale: Float = s, left: Float = 0f, top: Float = 0f) = render(w, h) { clipRect(left, top, left + pageW * scale, top + pageH * scale) { withTransform({ translate(left, top); scale(scale, scale, Offset.Zero) }) { drawInk(none, strokes, Rect(0f, 0f, pageW, pageH), null, scale, paths, stamps) } } }
        fun settle(strokes: List<Stroke>) { var n = 0; do { frame(strokes).asSkiaBitmap().close(); clock += 200 } while (pictures.nextFrameIn() != null && n++ < 400); assertTrue(n < 400, "never finished") }
        fun close() { pictures.drop(); stamps.close() }
    }
    /** (largest difference, pixels that differ by more than rounding) */
    private fun compare(a: ImageBitmap, b: ImageBitmap): Pair<Int, Int> { val p = a.toPixelMap(); val q = b.toPixelMap(); var worst = 0; var n = 0; for (y in 0 until a.height) for (x in 0 until a.width) { val c = p[x, y].toArgb(); val d = q[x, y].toArgb(); if (c == d) continue; var m = 0; for (k in 0..24 step 8) m = maxOf(m, abs((c ushr k and 255) - (d ushr k and 255))); worst = maxOf(worst, m); if (m > 3) n++ }; return worst to n }

    @Test fun everyEditShowsAtOnceAndNoFrameDrawsThePageAnew() {
        val pen = BrushSpec(BrushIds.FOUNTAIN, 0xFF2D3047.toInt(), 2.3f); val mark = BrushSpec(BrushIds.HIGHLIGHTER, 0x99FFBD44.toInt(), 10f)
        val base = List(400) { i -> wavy("stroke$i", 6f + i % 5 * 118f, 14f + i / 5 * 9.6f, if (i % 9 == 4) mark else pen) }
        for (scale in listOf(1f, 1.37f)) {
            val v = Screen((600 * scale).toInt(), (800 * scale).toInt(), 600f, 800f, scale)
            try {
                v.settle(base); assertEquals(1, v.pictures.count); val whole = v.frame(base); assertEquals(0, compare(whole, v.live(base)).second, "a finished picture is the page")
                val top = wavy("top", 30f, 100f, mark); val between = wavy("between", 200f, 300f, mark); val moved = base[210].let { Stroke(it.id, it.brush, wavy("x", 90f, 610f, pen).points) }
                val steps = linkedMapOf(
                    "written" to base + top, "a second one" to base + top + wavy("t2", 40f, 104f, pen), "undone" to base + top, "undone twice" to base, "erased" to base.filterIndexed { i, _ -> i != 133 }, "erased more" to base.filterIndexed { i, _ -> i !in 130..140 && i != 390 },
                    "erased and written" to base.filterIndexed { i, _ -> i != 133 } + top, "put between" to base.take(200) + between + base.drop(200), "sent to the back" to listOf(base[322]) + base.filterIndexed { i, _ -> i != 322 }, "brought to the front" to base.filterIndexed { i, _ -> i != 20 } + base[20],
                    "moved" to base.map { if (it.id == moved.id) moved else it }, "all gone" to emptyList(), "back again" to base,
                )
                for ((what, ink) in steps) {
                    val made = v.pictures.count; val f = v.frame(ink, busy = true); val (worst, n) = compare(f, v.live(ink))
                    // Along the edge of a spot Skia rounds the soft edge of a line a little differently.
                    assertTrue(worst <= 40 && n < 400, "$what at $scale: $n pixels differ, by up to $worst"); assertFalse(v.pictures.working, "$what: a new page picture was begun in the frame of the edit"); assertEquals(made, v.pictures.count)
                }
                // Resting: the new picture comes a little at a time, and then it is exact again.
                val ink = base.filterIndexed { i, _ -> i != 133 } + top; v.settle(ink); assertEquals(0, compare(v.frame(ink), v.live(ink)).second); assertNull(v.pictures.nextFrameIn())
            } finally { v.close() }
        }
    }

    @Test fun whileZoomingTheEarlierPictureStandsInWithTheNewestInk() {
        val pen = BrushSpec(BrushIds.FOUNTAIN, 0xFF2D3047.toInt(), 2.3f); val base = List(120) { i -> wavy("stroke$i", 10f + i % 4 * 74f, 14f + i / 4 * 12f, pen) }; val v = Screen(620, 800, 310f, 400f, 1f)
        try {
            v.settle(base); val red = wavy("red", 40f, 380f, BrushSpec(BrushIds.FOUNTAIN, 0xFFFF0000.toInt(), 6f)); val f = v.frame(base + red, scale = 1.5f).toPixelMap(); var seen = 0; for (y in 560 until 584) for (x in 60 until 240) if (f[x, y].red > 0.9f && f[x, y].green < 0.2f) seen++
            assertTrue(seen > 300, "the new stroke is there while pinching: $seen"); repeat(3) { v.frame(base + red, 1.5f + it * .1f) }; assertFalse(v.pictures.working)
            var n = 0; do { v.frame(base + red, 1.7f); v.clock += 50 } while (v.pictures.nextFrameIn() != null && n++ < 200); assertEquals(0, compare(v.frame(base + red, 1.7f), v.live(base + red, 1.7f)).second, "sharp once it holds still")
        } finally { v.close() }
    }

    @Test fun aSettledPageShowsAStampThatBecomesReadyLater() {
        val pen = BrushSpec(BrushIds.FOUNTAIN, 0xFF2D3047.toInt(), 2.3f); val base = List(64) { i -> wavy("dense-$i", 8f + i % 4 * 16f, 20f + i % 8 * 8f, pen) }; val preset = StampPresets.latest(BrushIds.STAMP_CHALK)
        val stamp = wavy("late-stamp", 24f, 151f, BrushSpec(BrushIds.STAMP_CHALK, 0xFF8A3B12.toInt(), preset.size, stamp = StampSpec(preset.label, preset.version, StampSeed.fromId("late-stamp")))); val strokes = base + stamp
        val v = Screen(240, 192, 240f, 192f, 1f, syncStamps = false); val sure = Screen(240, 192, 240f, 192f, 1f)
        try {
            // No render worker is started and no time is given: the stamp stays missing, so no picture may be made without it.
            repeat(30) { v.frame(strokes); v.clock += 500 }; assertEquals(0, v.pictures.count, "unfinished ink must not enter a page picture"); assertFalse(v.pictures.working)
            v.stamps.handOff(stamp, assertNotNull(StampStrokes.rasterize(StampStrokes.prepare(stamp), 1f))); v.settle(strokes); assertEquals(1, v.pictures.count); val far = compare(v.frame(strokes), v.live(strokes)); assertTrue(far.first <= 8, "$far") /* soft edges of many strokes over each other round differently on clear ground */
        } finally { v.close(); sure.close() }
    }

    @Test fun highlighterUnderInkLeavesTheInkItsOwnColour() {
        val ink = wavy("ink", 20f, 40f, BrushSpec("ballpoint", 0xFF101010.toInt(), 6f))
        val marker = wavy("mark", 20f, 40f, BrushSpec("highlighter", 0x80FFE000.toInt(), 24f))
        fun picture(strokes: List<Stroke>): ImageBitmap {
            val stamps = StampCache(syncOnly = true) {}
            return render(220, 100) { drawInk(none, strokes, Rect(0f, 0f, 220f, 100f), null, 1f, StrokePaths(), stamps) }.also { stamps.close() }
        }
        val alone = picture(listOf(ink)).toPixelMap()
        val over = picture(listOf(ink, marker)).toPixelMap()
        val under = picture(app.anotelly.core.model.PaintOrder.of(listOf(ink, marker), behind = true)).toPixelMap()
        var solid = 0
        var tinted = 0
        for (y in 0 until 100) for (x in 0 until 220) if (alone[x, y].red < 0.065f) { // solid ink, not its soft edge
            solid++
            assertEquals(alone[x, y], under[x, y], "ink at $x,$y")
            if (over[x, y] != alone[x, y]) tinted++
        }
        assertTrue(solid > 200 && tinted > solid / 2, "the old order tints the ink: $tinted of $solid")
    }

    private fun worstInside(a: ImageBitmap, b: ImageBitmap, w: Int, h: Int): Int {
        val pa = a.toPixelMap(); val pb = b.toPixelMap()
        var m = 0
        for (y in 0 until minOf(h, a.height)) for (x in 0 until minOf(w, a.width)) {
            val c = pa[x, y]; val d = pb[x, y]
            m = maxOf(m, (abs(c.red - d.red) * 255).toInt(), (abs(c.green - d.green) * 255).toInt(), (abs(c.blue - d.blue) * 255).toInt())
        }
        return m
    }

    private companion object {
        const val VIEW_W = 700f
        const val VIEW_H = 900f
    }
}
