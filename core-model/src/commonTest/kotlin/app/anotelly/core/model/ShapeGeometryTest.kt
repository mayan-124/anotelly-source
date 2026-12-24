package app.anotelly.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShapeGeometryTest {
    private fun shape(type: ShapeType, x: Float = 10f, y: Float = 20f, w: Float = 100f, h: Float = 60f, rot: Float = 0f) =
        PageElement("s", ElementKind.Shape.id, x, y, w, h, rotation = rot, shape = type.id)

    private fun near(a: Float, b: Float, eps: Float = 0.01f) = assertTrue(abs(a - b) <= eps, "$a vs $b")

    @Test fun everyShapeHasAnOutlineInsideItsBox() {
        for (t in ShapeType.entries) {
            val e = shape(t)
            val polys = ShapeGeometry.outline(e)
            assertTrue(polys.isNotEmpty(), t.id)
            for (p in polys) {
                var i = 0
                while (i < p.points.size) {
                    // Arrow heads may poke slightly outside, never by more than their size.
                    assertTrue(p.points[i] in (e.x - 12f)..(e.x + e.w + 12f), "${t.id} x")
                    assertTrue(p.points[i + 1] in (e.y - 12f)..(e.y + e.h + 12f), "${t.id} y")
                    i += 2
                }
            }
            assertEquals(!t.line, polys.first().closed, t.id)
        }
    }

    @Test fun flipMirrorsTheOutline() {
        val a = ShapeGeometry.outline(shape(ShapeType.Triangle)).first().points
        val b = ShapeGeometry.outline(shape(ShapeType.Triangle).copy(flipY = true)).first().points
        // The apex is on top; flipped it is at the bottom.
        near(a[1], 20f); near(b[1], 80f)
        val l = shape(ShapeType.Line).copy(flipX = true)
        val ends = ShapeGeometry.lineEnds(l)
        near(ends[0], 110f); near(ends[2], 10f)
    }

    @Test fun hitTestOutlineAndFill() {
        val r = shape(ShapeType.Rectangle)
        assertTrue(ShapeGeometry.hit(r, 10f, 50f, 4f))
        assertFalse(ShapeGeometry.hit(r, 60f, 50f, 4f), "unfilled: the middle is not a hit")
        assertTrue(ShapeGeometry.hit(r.copy(fill = 0xFF00FF00.toInt()), 60f, 50f, 4f))
        assertFalse(ShapeGeometry.hit(r, 200f, 200f, 4f))
    }

    @Test fun hitTestFollowsRotation() {
        val line = shape(ShapeType.Line, 0f, 0f, 100f, 0f).copy(rotation = (PI / 2).toFloat())
        // Turned a quarter: the line now runs top to bottom through x = 50.
        assertTrue(ShapeGeometry.hit(line, 50f, 20f, 3f))
        assertFalse(ShapeGeometry.hit(line, 20f, 0f, 3f))
    }

    @Test fun resizeKeepsTheOppositeCorner() {
        val e = shape(ShapeType.Rectangle)
        val r = ShapeGeometry.resize(e, BoxHandle.BottomRight, 160f, 120f)
        near(r.x, 10f); near(r.y, 20f); near(r.w, 150f); near(r.h, 100f)
        val t = ShapeGeometry.resize(e, BoxHandle.Top, 60f, 0f)
        near(t.y, 0f); near(t.h, 80f); near(t.x, 10f); near(t.w, 100f)
    }

    @Test fun resizePastTheAnchorMirrors() {
        val e = shape(ShapeType.Rectangle)
        val r = ShapeGeometry.resize(e, BoxHandle.Right, -40f, 50f)
        assertEquals(true, r.flipX)
        near(r.x, -40f); near(r.w, 50f)
        // Dragging the other side back over clears the flip.
        assertNull(ShapeGeometry.resize(r, BoxHandle.Left, 60f, 50f).flipX)
    }

    @Test fun resizeInTheTurnedFrame() {
        // Turned a half turn: the "right" handle is on the page's left side of the box.
        val e = shape(ShapeType.Rectangle, 0f, 0f, 100f, 40f, rot = PI.toFloat())
        val (hx, hy) = ShapeGeometry.handlePoint(e, BoxHandle.Right)
        near(hx, 0f); near(hy, 20f)
        val r = ShapeGeometry.resize(e, BoxHandle.Right, -50f, 20f)
        near(r.w, 150f); near(r.h, 40f)
        // The left side of the page-frame box (the anchor) stays at x = 100.
        near(r.x + r.w, 100f)
    }

    @Test fun aspectLockedCorner() {
        val e = shape(ShapeType.Ellipse, 0f, 0f, 100f, 50f)
        val r = ShapeGeometry.resize(e, BoxHandle.BottomRight, 300f, 100f, keepAspect = true)
        near(r.w / r.h, 2f)
    }

    @Test fun minimumSide() {
        val r = ShapeGeometry.resize(shape(ShapeType.Rectangle), BoxHandle.BottomRight, 11f, 21f)
        assertTrue(r.w >= ShapeGeometry.MIN_SIDE && r.h >= ShapeGeometry.MIN_SIDE)
    }

    @Test fun movingALineEnd() {
        val l = shape(ShapeType.Line, 0f, 0f, 100f, 50f)
        val m = ShapeGeometry.moveLineEnd(l, 1, 40f, -30f)
        val ends = ShapeGeometry.lineEnds(m)
        near(ends[0], 0f); near(ends[1], 0f); near(ends[2], 40f); near(ends[3], -30f)
    }

    @Test fun snapAngle() {
        val (x, y) = ShapeSnap.angle(100f, 10f, 15f)
        near(y, 0f, 0.5f); near(hypot(x, y), hypot(100f, 10f), 0.5f)
        val (dx, dy) = ShapeSnap.angle(50f, 52f, 45f)
        near(dx, dy, 0.1f)
        assertEquals(0f to 0f, ShapeSnap.angle(0f, 0f))
    }

    @Test fun snapGridAndTargets() {
        near(ShapeSnap.grid(37f, 20f), 40f)
        near(ShapeSnap.grid(37f, 0f), 37f)
        near(ShapeSnap.toTargets(52f, listOf(10f, 55f, 90f), 6f), 55f)
        near(ShapeSnap.toTargets(70f, listOf(10f, 55f, 90f), 6f), 70f)
        assertEquals(listOf(10f, 60f, 110f), ShapeSnap.targetsX(listOf(shape(ShapeType.Rectangle))))
    }

    @Test fun dashPatterns() {
        assertNull(ShapeGeometry.dashPattern(shape(ShapeType.Line)))
        assertNotNull(ShapeGeometry.dashPattern(shape(ShapeType.Line).copy(dash = "dashed")))
        assertEquals(2, ShapeGeometry.dashPattern(shape(ShapeType.Line).copy(dash = "dotted"))!!.size)
    }

    @Test fun elementRoundTripKeepsShapeFields() {
        val e = shape(ShapeType.Star).copy(fill = 0x80FF0000.toInt(), strokeW = 5f, dash = "dashed", flipX = true, bold = true, align = "center", list = "number", family = "serif", lineGap = 1.5f)
        assertEquals(e, PageElement.decode(PageElement.encode(e)))
        // An older element (no new fields) still decodes.
        val old = PageElement.decode("""{"id":"a","kind":"text","x":1,"y":2,"w":3,"h":4}""")
        assertNull(old.bold); assertNull(old.shape)
    }

    @Test fun mirroringAnElement() {
        val e = shape(ShapeType.Triangle, 0f, 0f, 100f, 50f)
        val flipH = Affine(-1f, 0f, 0f, 1f, 200f, 0f)
        val m = e.transformed(flipH)
        near(m.x, 100f); near(m.w, 100f)
        assertEquals(true, m.flipX)
        // Mirroring twice is the identity on the flip state.
        val back = m.transformed(Affine(-1f, 0f, 0f, 1f, 200f, 0f))
        assertNull(back.flipX)
        near(back.x, 0f)
        // Text only moves and keeps its angle.
        val t = PageElement("t", ElementKind.Text.id, 0f, 0f, 100f, 50f, rotation = 0.3f, text = "hi")
        val tm = t.transformed(flipH)
        near(tm.rotation, 0.3f); assertNull(tm.flipX); near(tm.x, 100f)
    }
}
