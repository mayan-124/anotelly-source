package app.anotelly.core.ui

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.DsElevation
import app.anotelly.core.ui.design.softShadow
import kotlin.random.Random
import kotlin.test.*
import app.anotelly.core.model.Rect as PageRect

/** Leaving out what a page covers must not change a pixel (the soft light and the shadow round by up to three steps of 255). */
class DeskPaintTest {
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class) private val skia = androidx.compose.ui.platform.registerSkikoComposeImplementation()
    private val stacked = lightPaper.onDesk(false); private val night = darkDeskLightPaper.onDesk(true)

    /** One sheet as it was drawn before: everything in full, the page on top. */
    private fun DrawScope.whole(p: PaperColors, l: Float, t: Float, w: Float, h: Float) {
        val s = Size(w, h); if (!p.stacked) { drawRect(p.pageShadow, Offset(l + 2f, t + 3f), s); drawRect(p.paper, Offset(l, t), s); return }
        val round = CornerRadius(DeskRadius.paper.toPx()); fun under(by: Float, c: Color) { drawRoundRect(p.sheetEdge, Offset(l + by, t + by + 1.dp.toPx()), s, round); drawRoundRect(c, Offset(l + by, t + by), s, round) }
        under(8.dp.toPx(), p.sheetBottom); under(4.dp.toPx(), p.sheetMiddle); softShadow(RoundRect(l, t, l + w, t + h, round), DsElevation.Sheet.dp.toPx()); drawRoundRect(p.paper, Offset(l, t), s, round)
    }
    private fun render(density: Float, draw: DrawScope.() -> Unit): PixelMap { val i = ImageBitmap(360, 480); CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(i), Size(360f, 480f), draw); return i.toPixelMap() }

    @Test fun theDeskAndItsSheetsLookAsBefore() {
        val places = listOf(listOf(PageRect(40f, 30f, 300f, 400f)), listOf(PageRect(20.4f, -200.7f, 330.2f, 180.6f), PageRect(20.4f, 205.3f, 330.2f, 700f)), listOf(PageRect(-500f, -500f, 900f, 900f)), listOf(PageRect(10f, 20f, 170f, 240f), PageRect(190f, 20f, 350f, 300f)), listOf(PageRect(100f, 100f, 112f, 111f)), emptyList())
        for (p in listOf(stacked, night, lightPaper, darkPaper)) for (d in listOf(1f, 2.25f)) for (l in places) {
            val a = render(d) { drawDesk(p); for (r in l) whole(p, r.left, r.top, r.width, r.height) }
            val b = render(d) { drawDesk(p, l.mapNotNull { sheetInside(p, it.left, it.top, it.width, it.height) }); for (r in l) drawSheet(p, r.left, r.top, r.width, r.height) }
            // The soft light and the shadow round by up to three steps of 255; a few pixels on the sheets' edges a little more.
            var edge = 0; var worst = 0f
            for (y in 0 until 480) for (x in 0 until 360) { val m = a[x, y]; val n = b[x, y]; if (m == n) continue; val by = 255 * maxOf(kotlin.math.abs(m.red - n.red), kotlin.math.abs(m.green - n.green), kotlin.math.abs(m.blue - n.blue)); if (by > 3.1f) { edge++; worst = maxOf(worst, by) } }
            assertTrue(edge <= 4 && worst <= 12f, "density $d, $l: $edge pixels differ, by up to $worst")
        }
    }

    @Test fun theStripsAreExactlyTheRest() {
        val rnd = Random(3); val area = PageRect(0f, 0f, 40f, 40f)
        repeat(300) {
            val c = List(rnd.nextInt(5)) { val x = rnd.nextInt(-5, 35).toFloat(); val y = rnd.nextInt(-5, 35).toFloat(); PageRect(x, y, x + rnd.nextInt(1, 30), y + rnd.nextInt(1, 30)) }; val r = uncovered(area, c)
            for (x in 0 until 40) for (y in 0 until 40) { val px = x + .5f; val py = y + .5f; assertEquals(if (c.any { it.contains(px, py) }) 0 else 1, r.count { it.contains(px, py) }, "$c at $x,$y") }
        }
    }
}
