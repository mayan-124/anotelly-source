package app.anotelly.core.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import app.anotelly.core.model.CoverLook
import app.anotelly.core.model.CoverStyle

/*
 * The artwork on notebook covers, original and drawn in code, so it is sharp at any size (docs/features/visual-redesign.md).
 * Each picture uses the cover's own colour in lighter and darker tones with one warm accent. It comes in two layers: what lies on the
 * cloth behind the first page ([drawCoverBack]), and what stands in front of the page's foot ([drawCoverFront]).
 */

private val SUN = Color(0xFFF7C863)
private val CREAM = Color(0xFFF8EFD8)

private fun Color.up(by: Float) = lerp(this, CREAM, by)
private fun Color.down(by: Float) = lerp(this, Color(0xFF0B1020), by)

/** The part of the board's height, from the top, that the page may fill before the art in front of it begins to matter. */
internal const val PAGE_FOOT = 0.80f

internal fun DrawScope.drawCoverBack(look: CoverLook, w: Float, h: Float) {
    val base = look.cloth
    when (look.style) {
        CoverStyle.Hills -> drawRect(Brush.verticalGradient(listOf(base, base.up(0.26f)), 0f, h * 0.8f), Offset.Zero, Size(w, h))
        CoverStyle.Orbit -> {
            drawRect(Brush.verticalGradient(listOf(base, base.down(0.30f)), 0f, h), Offset.Zero, Size(w, h))
            for ((x, y) in listOf(0.94f to 0.12f, 0.95f to 0.36f, 0.94f to 0.58f, 0.13f to 0.30f, 0.13f to 0.62f)) drawCircle(CREAM.copy(alpha = 0.8f), w * 0.009f, Offset(w * x, h * y))
        }
        CoverStyle.Dots -> {
            val step = w / 11f
            var row = 0
            var y = step / 2
            while (y < h) {
                var x = step / 2 + if (row % 2 == 1) step / 2 else 0f
                while (x < w) { drawCircle(base.up(0.34f), step * 0.14f, Offset(x, y)); x += step }
                y += step * 0.8f; row++
            }
        }
        CoverStyle.Stripes -> {
            val step = w / 7f
            for (n in 0..7) if (n % 2 == 1) drawRect(base.up(0.20f), Offset(n * step, 0f), Size(step, h))
        }
        CoverStyle.Plain -> {
            val m = w * 0.07f
            val left = w * 0.10f + m
            drawRoundRect(base.up(0.45f), Offset(left, m), Size(w - left - m, h - 2 * m), CornerRadius(w * 0.02f), style = Stroke(w * 0.007f))
            drawRoundRect(base.up(0.45f), Offset(left + m * 0.35f, m * 1.35f), Size(w - left - m * 1.7f, h - 2.7f * m), CornerRadius(w * 0.012f), style = Stroke(w * 0.004f))
        }
        else -> Unit
    }
}

internal fun DrawScope.drawCoverFront(look: CoverLook, w: Float, h: Float) {
    when (look.style) {
        CoverStyle.Hills -> hills(look.cloth, w, h)
        CoverStyle.Arches -> arches(look.cloth, w, h)
        CoverStyle.Leaves -> leaves(look.cloth, w, h)
        CoverStyle.Orbit -> orbit(look.cloth, w, h)
        else -> Unit
    }
}

/** A soft edge where the art stands in front of the page. */
private fun DrawScope.lift(shape: Path, w: Float) {
    for (n in 1..4) drawPath(shape, Color(0xFF0B1020).copy(alpha = 0.05f), style = Stroke(w * 0.012f * n))
}

/** Rolling hills, the sun going down behind them. */
private fun DrawScope.hills(base: Color, w: Float, h: Float) {
    fun hill(left: Float, c1: Float, c2: Float, right: Float) = Path().apply { moveTo(0f, h * left); cubicTo(w * 0.30f, h * c1, w * 0.62f, h * c2, w, h * right); lineTo(w, h); lineTo(0f, h); close() }
    val sun = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.77f, h * 0.70f), w * 0.125f)) }
    lift(sun, w)
    drawPath(sun, Brush.verticalGradient(listOf(Color(0xFFFFDB82), Color(0xFFF5A94A)), h * 0.62f, h * 0.80f))
    val back = hill(0.74f, 0.64f, 0.80f, 0.69f)
    lift(back, w)
    drawPath(back, Brush.verticalGradient(listOf(base.up(0.52f), base.up(0.30f)), h * 0.66f, h * 0.85f))
    drawPath(hill(0.80f, 0.88f, 0.72f, 0.81f), Brush.verticalGradient(listOf(base.up(0.24f), base), h * 0.74f, h * 0.92f))
    drawPath(hill(0.92f, 0.81f, 0.95f, 0.87f), base.down(0.18f))
    drawPath(hill(0.96f, 0.99f, 0.91f, 0.95f), base.down(0.40f))
}

/** Two rows of quarter circles along the foot. */
private fun DrawScope.arches(base: Color, w: Float, h: Float) {
    val left = w * 0.10f
    val cell = (w - left) / 5f
    val top = h - 2 * cell
    lift(Path().apply { moveTo(left, top); lineTo(w, top) }, w)
    val coral = Color(0xFFF08A6B)
    val tones = listOf(base.up(0.45f), SUN, base.up(0.22f), coral, base.up(0.38f), coral, base.up(0.30f), CREAM, base.up(0.50f), SUN)
    // Which corner each quarter circle grows from; -1 is a full disc.
    val turn = listOf(2, 0, 3, 1, 2, 0, 3, -1, 2, 0)
    for (n in 0 until 10) {
        val x = left + (n % 5) * cell
        val y = top + (n / 5) * cell
        drawRect(if ((n + n / 5) % 2 == 0) base.down(0.30f) else base.down(0.12f), Offset(x, y), Size(cell + 0.5f, cell + 0.5f))
        when (val t = turn[n]) {
            -1 -> { drawCircle(tones[n], cell * 0.38f, Offset(x + cell / 2, y + cell / 2)); drawCircle(base.down(0.3f), cell * 0.16f, Offset(x + cell / 2, y + cell / 2)) }
            else -> {
                val cx = x + if (t == 1 || t == 2) cell else 0f
                val cy = y + if (t >= 2) cell else 0f
                drawArc(tones[n], t * 90f, 90f, true, Offset(cx - cell, cy - cell), Size(cell * 2, cell * 2))
                if (n % 2 == 0) drawArc(base.down(0.22f), t * 90f, 90f, true, Offset(cx - cell * 0.5f, cy - cell * 0.5f), Size(cell, cell))
            }
        }
    }
}

/** Sprigs growing up over the page's lower corners. */
private fun DrawScope.leaves(base: Color, w: Float, h: Float) {
    fun sprig(x: Float, lean: Float, tall: Float, color: Color, vein: Color, pairs: Int, big: Float) = withTransform({ translate(x, h * 1.03f); rotate(lean, Offset.Zero) }) {
        val len = h * tall
        val stem = w * 0.010f
        drawLine(color, Offset.Zero, Offset(0f, -len), stem, StrokeCap.Round)
        fun leaf(at: Float, angle: Float, size: Float) = withTransform({ translate(0f, -len * at); rotate(angle, Offset.Zero) }) {
            val p = Path().apply { moveTo(0f, 0f); cubicTo(size * 0.42f, -size * 0.25f, size * 0.40f, -size * 0.75f, 0f, -size); cubicTo(-size * 0.40f, -size * 0.75f, -size * 0.42f, -size * 0.25f, 0f, 0f); close() }
            lift(p, w * 0.6f)
            drawPath(p, Brush.verticalGradient(listOf(color.up(0.18f), color), -size, 0f))
            drawLine(vein, Offset(0f, -size * 0.08f), Offset(0f, -size * 0.80f), stem * 0.6f, StrokeCap.Round)
        }
        for (n in 0 until pairs) {
            val at = 0.14f + n * (0.72f / pairs)
            val s = w * (big - n * 0.022f)
            leaf(at, 54f, s); leaf(at + 0.05f, -54f, s)
        }
        leaf(0.94f, 0f, w * big * 0.7f)
    }
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, base.down(0.30f)), h * 0.80f, h), Offset(0f, h * 0.80f), Size(w, h * 0.20f))
    sprig(w * 0.58f, 4f, 0.24f, base.up(0.18f), base.down(0.05f), 3, 0.18f)
    sprig(w * 0.90f, 8f, 0.40f, base.up(0.50f), base.up(0.20f), 4, 0.22f)
    sprig(w * 0.26f, -8f, 0.32f, base.up(0.36f), base.up(0.08f), 3, 0.22f)
    for ((x, y) in listOf(0.68f to 0.80f, 0.74f to 0.84f, 0.45f to 0.86f, 0.40f to 0.82f)) { drawCircle(Color(0xFFF08A6B), w * 0.024f, Offset(w * x, h * y)); drawCircle(SUN, w * 0.012f, Offset(w * x - w * 0.006f, h * y - w * 0.006f)) }
}

/** A sun rising at the foot, with rings and planets round it. */
private fun DrawScope.orbit(base: Color, w: Float, h: Float) {
    val c = Offset(w * 0.55f, h * 1.02f)
    fun ring(n: Int) = w * (0.13f + 0.105f * n)
    lift(Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, ring(4))) }, w)
    for (n in 4 downTo 1) drawCircle(lerp(base.down(0.34f), base.up(0.40f), (4 - n) / 3.5f), ring(n), c)
    for (n in 1..4) drawCircle(CREAM.copy(alpha = 0.6f), ring(n), c, style = Stroke(w * 0.006f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE08E), Color(0xFFF5A94A)), c, w * 0.15f), w * 0.14f, c)
    fun planet(n: Int, degrees: Float, size: Float, color: Color) {
        val a = degrees * kotlin.math.PI / 180
        val at = Offset(c.x + (ring(n) * kotlin.math.cos(a)).toFloat(), c.y + (ring(n) * kotlin.math.sin(a)).toFloat())
        drawCircle(Brush.radialGradient(listOf(color.lit2(), color), at - Offset(w * size * 0.35f, w * size * 0.35f), w * size * 1.3f), w * size, at)
    }
    planet(1, 230f, 0.020f, CREAM); planet(2, 305f, 0.034f, Color(0xFF7FD1C8)); planet(3, 222f, 0.046f, Color(0xFFF08A6B)); planet(4, 285f, 0.030f, SUN)
}

private fun Color.lit2() = lerp(this, Color.White, 0.55f)

/** The app's logo in [box] px: a bound notebook, a highlighter stroke on it and the pen lying across. Also the source of the app icons. */
internal fun DrawScope.drawAppMark(box: Float) = withTransform({ scale(box / 48f, box / 48f, Offset.Zero) }) {
    val blue = Color(0xFF3346B4)
    drawRoundRect(Color(0x1F101828), Offset(6f, 5.5f), Size(33f, 41f), CornerRadius(5f))
    drawRoundRect(lerp(blue, Color.Black, 0.45f), Offset(6f, 4f), Size(33f, 41f), CornerRadius(5f))
    drawRoundRect(Color(0xFFF6F1E4), Offset(8f, 5f), Size(30f, 38f), CornerRadius(3.5f))
    drawRoundRect(Brush.linearGradient(listOf(lerp(blue, Color.White, 0.22f), blue, lerp(blue, Color.Black, 0.18f)), Offset(6f, 2f), Offset(38f, 42f)), Offset(6f, 2.5f), Size(30.5f, 38.5f), CornerRadius(4.5f))
    drawRect(Color(0x33000000), Offset(11f, 2.5f), Size(1.6f, 38.5f))
    val swipe = Path().apply { moveTo(17.5f, 11f); lineTo(33f, 10f); lineTo(31.5f, 16.5f); lineTo(16f, 17.5f); close() }
    drawPath(swipe, Color(0xFFFFDF5E))
    withTransform({ translate(11.5f, 11.5f); scale(0.74f, 0.74f, Offset.Zero) }) { drawFountainPen(Color(0xFFF4F6FC)) }
}

private fun DrawScope.drawFountainPen(ink: Color) = with(app.anotelly.core.ui.shell.PenPicture) { draw(ink) }
