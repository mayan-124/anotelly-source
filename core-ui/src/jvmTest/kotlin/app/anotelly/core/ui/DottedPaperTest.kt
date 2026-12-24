package app.anotelly.core.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.model.Template
import kotlin.test.*

/** Dotted paper is drawn as one repeated picture: every dot must still be where it was, at every zoom, and none outside the page. */
class DottedPaperTest {
    @Test fun everyDotIsInItsPlaceAtEveryZoom() {
        androidx.compose.ui.ImageComposeScene(1, 1) { }.close() // starts Compose's drawing
        val colours = PaperColors(desk = Color.Gray, paper = Color.White, rule = Color.Gray, dot = Color.Black, pageShadow = Color.Transparent)
        for (scale in listOf(1f, 1.37f, 2f, 2.61f, 4.2f)) for (scroll in listOf(0f, 13.4f, -211.7f)) {
            val w = 1100; val h = 900; val img = ImageBitmap(w, h); val ox = 7.3f; val oy = 20.6f + scroll; val pageW = 595f; val pageH = 842f
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(w.toFloat(), h.toFloat())) {
                drawTemplate(Template.Dotted, pageW, pageH, ox, oy, scale, colours, maxOf(0f, oy), minOf(h.toFloat(), oy + pageH * scale))
            }
            val px = img.toPixelMap(); val s = TemplateMetrics.DOT_SPACING; var seen = 0; val where = "zoom $scale, scroll $scroll"
            fun ink(x: Float, y: Float): Float { var a = 0f; for (dx in -1..1) for (dy in -1..1) { val u = x.toInt() + dx; val v = y.toInt() + dy; if (u in 0 until w && v in 0 until h) a = maxOf(a, px[u, v].alpha) }; return a }
            var row = 1
            while (row * s <= pageH) {
                var col = 1
                while (col * s < pageW) {
                    val x = ox + col * s * scale; val y = oy + row * s * scale
                    if (x > 4 && x < w - 4 && y > maxOf(4f, oy) + 4 && y < h - 4) { assertTrue(ink(x, y) > 0.5f, "$where: a dot at column $col, row $row"); assertTrue(ink(x + s * scale / 2, y + s * scale / 2) < 0.1f || x + s * scale / 2 >= w - 2 || y + s * scale / 2 >= h - 2, "$where: clean between the dots"); seen++ }
                    col++
                }
                row++
            }
            assertTrue(seen > 100, "$where: $seen dots looked at")
            // Nothing before the page's left edge or past its right edge.
            for (y in 0 until h step 3) { for (x in 0 until ox.toInt()) assertEquals(0f, px[x, y].alpha, where); val r = (ox + pageW * scale).toInt() + 2; if (r < w) for (x in r until w step 3) assertEquals(0f, px[x, y].alpha, where) }
        }
    }
}
