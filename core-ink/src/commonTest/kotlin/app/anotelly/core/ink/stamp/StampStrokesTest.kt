package app.anotelly.core.ink.stamp

import app.anotelly.core.ink.Eraser
import app.anotelly.core.model.Affine
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.splitByPolygon
import app.anotelly.core.model.transformed
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StampStrokesTest {
    private fun points(n: Int = 160): StrokePoints {
        val b = StrokePoints.Builder()
        for (i in 0 until n) b.add(20f + i * 0.8f, 50f + 9f * sin(i / 14f), 0.3f + 0.6f * sin(i / 50f).let { abs(it) }, 0.4f, 0.7f, i * 5)
        return b.build()
    }

    private fun stroke(brushId: String, id: String = "s1", spec: StampSpec? = null) =
        Stroke(id, BrushSpec(brushId, 0xFF223344.toInt(), StampPresets.latest(brushId).size, stamp = spec ?: StampStrokes.spec(StampPresets.latest(brushId), "x", id)), points())

    /** The dabs of [whole] that lie on [piece]'s path segment equal [piece]'s dabs. */
    private fun assertPieceKeepsDabs(whole: StampStrokes.Prepared, piece: StampStrokes.Prepared) {
        assertTrue(piece.dabs.size > 3, "piece has dabs")
        // Find the piece's first dab in the whole stroke, then compare the rest one to one.
        val x0 = piece.dabs.x(0); val y0 = piece.dabs.y(0)
        var k = (0 until whole.dabs.size).minBy { abs(whole.dabs.x(it) - x0) + abs(whole.dabs.y(it) - y0) }
        for (i in 0 until piece.dabs.size) {
            if (k >= whole.dabs.size) break
            for (f in 0 until DabBuffer.STRIDE) {
                assertEquals(whole.dabs.data[k * DabBuffer.STRIDE + f], piece.dabs.data[i * DabBuffer.STRIDE + f], 0.02f, "dab $i field $f")
            }
            k++
        }
    }

    @Test
    fun partlyErasedStrokesKeepTheirDabs() {
        for (id in BrushIds.STAMP_ALL) {
            val s = stroke(id)
            val whole = StampStrokes.prepare(s)
            val pieces = Eraser.splitAt(s, s.points.x(60), s.points.y(60), 3f, idGen = { "piece" })!!
            assertEquals(2, pieces.size, id)
            assertPieceKeepsDabs(whole, StampStrokes.prepare(pieces[1]))
            // And a piece of the piece.
            val p2 = Eraser.splitAt(pieces[1], pieces[1].points.x(50), pieces[1].points.y(50), 2f) { "p2" }!!
            assertPieceKeepsDabs(whole, StampStrokes.prepare(p2.last()))
        }
    }

    @Test
    fun lassoCutPiecesKeepTheirDabs() {
        val s = stroke(BrushIds.STAMP_CHALK)
        val whole = StampStrokes.prepare(s)
        val split = s.points.splitByPolygon(floatArrayOf(60f, 0f, 90f, 0f, 90f, 100f, 60f, 100f))
        val inside = StampStrokes.piece(s, "in", split.inside[0], split.insideStarts[0])
        val after = StampStrokes.piece(s, "out", split.outside[1], split.outsideStarts[1])
        assertPieceKeepsDabs(whole, StampStrokes.prepare(inside))
        assertPieceKeepsDabs(whole, StampStrokes.prepare(after))
    }

    @Test
    fun movedStrokesKeepTheirMarks() {
        val s = stroke(BrushIds.STAMP_PAINT)
        val moved = s.transformed(Affine.translate(40f, 25f), "other-id")
        val a = StampStrokes.prepare(s); val b = StampStrokes.prepare(moved)
        assertEquals(a.dabs.size, b.dabs.size)
        for (i in 0 until a.dabs.size) {
            assertEquals(a.dabs.x(i) + 40f, b.dabs.x(i), 0.02f)
            assertEquals(a.dabs.radius(i), b.dabs.radius(i), 1e-3f)
            assertEquals(a.dabs.alpha(i), b.dabs.alpha(i), 1e-4f)
        }
        // Same pixels, shifted (grain moves with the stroke).
        val pa = StampStrokes.rasterize(a, 3f)!!; val pb = StampStrokes.rasterize(b, 3f)!!
        assertEquals(pa.width, pb.width); assertEquals(pa.height, pb.height)
        var maxDiff = 0
        for (i in pa.argb.indices) maxDiff = maxOf(maxDiff, abs((pa.argb[i] ushr 24) - (pb.argb[i] ushr 24)))
        assertTrue(maxDiff <= 6, "alpha differs by $maxDiff")
    }

    @Test
    fun aNewPresetVersionNeverRestylesOldStrokes() {
        val v1 = StampPresets.pencil
        val v2 = v1.copy(version = 2, flow = 0.9f, grain = 0.2f)
        val reg = StampPresetRegistry(listOf(v1, v2))
        val old = stroke(BrushIds.STAMP_PENCIL, spec = StampSpec("Pencil", version = 1, seed = 4))
        assertEquals(v1.copy(size = old.brush.baseWidth), StampStrokes.preset(old.brush, reg))
        val new = stroke(BrushIds.STAMP_PENCIL, spec = StampSpec("Pencil", version = 2, seed = 4))
        assertEquals(0.9f, StampStrokes.preset(new.brush, reg).flow)
        // A version from a newer app falls back to the newest known.
        assertEquals(2, StampStrokes.preset(stroke(BrushIds.STAMP_PENCIL, spec = StampSpec("P", version = 7)).brush, reg).version)
        // The user's own changes apply on top of the stored version.
        val mine = stroke(BrushIds.STAMP_PENCIL, spec = StampSpec("Mine", version = 1, params = mapOf(StampParam.Flow.key to 0.3f)))
        assertEquals(0.3f, StampStrokes.preset(mine.brush, reg).flow)
        assertEquals(v1.grain, StampStrokes.preset(mine.brush, reg).grain)
    }

    @Test
    fun specStoresOnlyTheUsersChanges() {
        val edited = StampPresets.chalk.copy(size = 30f).with(StampParam.Scatter, 0.5f)
        val spec = StampStrokes.spec(edited, "Wide chalk", "abc")
        assertEquals(mapOf(StampParam.Scatter.key to 0.5f), spec.params)
        assertEquals(StampSeed.fromId("abc"), spec.seed)
        assertEquals("Wide chalk", spec.name)
    }

    @Test
    fun boundsCoverEveryInkedPixel() {
        for (id in BrushIds.STAMP_ALL) {
            val p = StampStrokes.prepare(stroke(id))
            val px = StampStrokes.rasterize(p, 2f)!!
            val r = px.pageRect
            assertTrue(r.left <= p.bounds.left && r.right >= p.bounds.right, id)
            // Nothing at the image's outer edge (it holds the whole stroke).
            for (x in 0 until px.width) { assertEquals(0, px.argb[x] ushr 24, "$id top edge"); assertEquals(0, px.argb[(px.height - 1) * px.width + x] ushr 24, "$id bottom edge") }
        }
    }

    @Test
    fun hugeAreasAreDrawnAtALowerScale() {
        val p = StampStrokes.prepare(stroke(BrushIds.STAMP_AIRBRUSH))
        val px = StampStrokes.rasterize(p, 40f, maxPixels = 200_000)!!
        assertTrue(px.width * px.height <= 230_000)
        assertTrue(px.scale < 40f)
    }

    @Test
    fun clippedRasterMatchesTheFullOne() {
        val p = StampStrokes.prepare(stroke(BrushIds.STAMP_CHALK))
        val full = StampStrokes.rasterize(p, 2f)!!
        val clip = StampStrokes.rasterize(p, 2f, app.anotelly.core.model.Rect(60f, 0f, 90f, 200f))!!
        assertTrue(clip.width < full.width)
        // A pixel well inside the clip is the same in both.
        val gx = 75 * 2; val gy = clip.top + clip.height / 2
        assertEquals(full.argb[(gy - full.top) * full.width + (gx - full.left)], clip.argb[(gy - clip.top) * clip.width + (gx - clip.left)])
    }
}
