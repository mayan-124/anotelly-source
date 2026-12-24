package app.anotelly.core.ui.design

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Desk's page shadow draws rounded rectangles instead of a path per layer: the pixels must not change. */
class SoftShadowTest {
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private val skia = androidx.compose.ui.platform.registerSkikoComposeImplementation()

    /** The shadow as it was drawn before: one new path per layer. */
    private fun DrawScope.pathShadow(rr: RoundRect, e: Float) {
        val layers = 5
        for (k in layers downTo 1) {
            val g = e * k / layers * 0.9f
            val grow = { r: CornerRadius -> CornerRadius(r.x + g, r.y + g) }
            val r = RoundRect(
                rr.left - g, rr.top - g + e * 0.45f, rr.right + g, rr.bottom + g + e * 0.45f,
                grow(rr.topLeftCornerRadius), grow(rr.topRightCornerRadius), grow(rr.bottomRightCornerRadius), grow(rr.bottomLeftCornerRadius),
            )
            drawPath(Path().apply { addRoundRect(r) }, Color.Black.copy(alpha = 0.012f + 0.004f * (layers - k) * (e / 8f)))
        }
    }

    private fun render(draw: DrawScope.() -> Unit): ImageBitmap {
        val img = ImageBitmap(400, 500)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(400f, 500f)) {
            drawRect(Color.White)
            draw()
        }
        return img
    }

    private fun worstDifference(a: ImageBitmap, b: ImageBitmap): Int {
        val pa = a.toPixelMap(); val pb = b.toPixelMap()
        var worst = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val c = pa[x, y]; val d = pb[x, y]
            worst = maxOf(worst, abs(c.red - d.red).times(255).toInt(), abs(c.green - d.green).times(255).toInt(), abs(c.blue - d.blue).times(255).toInt(), abs(c.alpha - d.alpha).times(255).toInt())
        }
        return worst
    }

    @Test
    fun aPageShadowLooksTheSameDrawnAsRoundedRectangles() {
        val page = RoundRect(60f, 70f, 340f, 430f, CornerRadius(12f))
        for (e in listOf(2f, 8f, 16f)) {
            val before = render { pathShadow(page, e) }
            val after = render { softShadow(page, e) }
            val worst = worstDifference(before, after)
            assertTrue(worst <= 1, "elevation $e: pixels differ by up to $worst of 255")
        }
    }

    @Test
    fun shapesWithDifferentCornersStillDrawTheirShadow() {
        val odd = RoundRect(60f, 70f, 340f, 430f, CornerRadius(30f), CornerRadius(4f), CornerRadius(30f), CornerRadius(4f))
        val before = render { pathShadow(odd, 8f) }
        val after = render { softShadow(odd, 8f) }
        assertTrue(worstDifference(before, after) <= 1)
    }
}
