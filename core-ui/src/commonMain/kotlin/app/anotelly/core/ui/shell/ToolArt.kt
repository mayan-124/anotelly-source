package app.anotelly.core.ui.shell

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The tools as real objects, drawn by us (docs/features/visual-redesign.md): one box of 48 units, one light from the upper left.
 * Every surface is one of a few materials (lacquer, polished gold, polished steel, rubber, glass), parts darken where they meet,
 * and shadows fall softly. Long tools stand straight up with the tip at the top.
 */

private fun rgb(v: Long) = Color(0xFF000000L or v)
private fun Color.lit(by: Float) = lerp(this, Color.White, by)
private fun Color.shaded(by: Float) = lerp(this, rgb(0x080B16), by)

// ---- Materials. Across a round body; its lit side is at the right of the local axis, because the tool is turned or mirrored after it is drawn.

/** Glossy lacquer: a crisp line of light, a deep far side and a little light coming back round the edge. */
private fun lacquer(c: Color, half: Float) = Brush.horizontalGradient(
    0f to c.shaded(0.30f), 0.07f to c.lit(0.14f), 0.20f to c.shaded(0.46f), 0.46f to c.shaded(0.06f), 0.61f to c.lit(0.10f), 0.655f to c.lit(0.88f),
    0.74f to c.lit(0.80f), 0.785f to c.lit(0.16f), 0.93f to c, 1f to c.shaded(0.26f), startX = -half, endX = half,
)

/** Soft, dull stuff: rubber, satin plastic. */
private fun satin(c: Color, half: Float) = Brush.horizontalGradient(
    0f to c.shaded(0.34f), 0.10f to c.shaded(0.18f), 0.45f to c, 0.72f to c.lit(0.42f), 0.88f to c.lit(0.16f), 1f to c.shaded(0.08f), startX = -half, endX = half,
)

private fun metal(half: Float, vararg tones: Long) = Brush.horizontalGradient(
    0f to rgb(tones[0]), 0.09f to rgb(tones[1]), 0.24f to rgb(tones[2]), 0.48f to rgb(tones[3]), 0.65f to rgb(tones[4]), 0.75f to rgb(tones[4]), 0.85f to rgb(tones[3]), 1f to rgb(tones[0]),
    startX = -half, endX = half,
)
private fun gold(half: Float) = metal(half, 0x8A5C14, 0xD6A244, 0x7C5210, 0xDDAA48, 0xFFF4CC)
private fun steel(half: Float) = metal(half, 0x5C6475, 0xB4BCC9, 0x4B5364, 0xB2BAC7, 0xFFFFFF)

/** Polished metal seen from the front: light and dark turn with the angle. */
private fun ringOf(at: Offset, dark: Long, mid: Long, light: Long) = Brush.sweepGradient(
    listOf(rgb(mid), rgb(dark), rgb(mid), rgb(light), rgb(mid), rgb(light), rgb(mid), rgb(dark), rgb(mid)), at,
)

// ---- Shadows and seams

private const val SOFT = 9

/** A blurred shadow of a line [width] wide: many thin passes, faint at the rim and full in the middle. */
private fun DrawScope.shade(from: Offset, to: Offset, width: Float, blur: Float = 4f, strength: Float = 0.30f) {
    for (n in 0 until SOFT) drawLine(Color(0xFF0B1020).copy(alpha = strength / SOFT), from, to, (width + blur * (1f - 2f * n / (SOFT - 1))).coerceAtLeast(0.2f), StrokeCap.Round)
}

/** The same for a shape, moved to where its shadow falls. */
private fun DrawScope.shade(shape: Path, dx: Float = 1.2f, dy: Float = 2f, blur: Float = 4.5f, strength: Float = 0.26f) = withTransform({ translate(dx, dy) }) {
    drawPath(shape, Color(0xFF0B1020).copy(alpha = strength * 0.4f))
    for (n in 1..SOFT) drawPath(shape, Color(0xFF0B1020).copy(alpha = strength * 0.6f / SOFT), style = Stroke(blur * n / SOFT, join = StrokeJoin.Round))
}

/** The dark line where one part goes into the next, across the tool at [y]. */
private fun DrawScope.seam(y: Float, half: Float, deep: Float = 1.6f) =
    drawRect(Brush.verticalGradient(listOf(Color(0x8C05070F), Color.Transparent), y, y + deep), Offset(-half, y), Size(half * 2, deep))

private fun DrawScope.body(brush: Brush, half: Float, y: Float, h: Float, r: Float = 0f) = drawRoundRect(brush, Offset(-half, y), Size(half * 2, h), CornerRadius(r))

private fun shape(vararg xy: Float) = Path().apply { moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1]); close() }

/**
 * Draws a long tool standing straight up, its tip at the top (owner's choice), in a frame whose origin is the tip and whose y runs down
 * the tool. [stout] widens it, so a thin tool fills its place. [across] lays it over the box instead, for the logo.
 */
private fun DrawScope.held(width: Float, length: Float, stout: Float = 1.35f, across: Boolean = false, draw: DrawScope.() -> Unit) {
    if (across) {
        shade(Offset(14f, 42f), Offset(9f + length * 0.66f, 46.5f - length * 0.66f), width * 0.55f, blur = width * 0.55f)
        withTransform({ translate(6f, 42f); rotate(225f, Offset.Zero) }, draw)
        return
    }
    val k = 47f / length
    val w = width * stout * k
    shade(Offset(25f, 19f), Offset(25f, 47f - w * 0.35f), w * 0.86f, blur = w * 0.26f, strength = 0.30f)
    // Mirrored, so the lit side of each material faces the light on the left.
    withTransform({ translate(24f, 0.4f); scale(-k * stout, k, Offset.Zero) }, draw)
}

/**
 * Tool [id] filling this canvas. [ink] is the colour in the pen or highlighter; [edge] a faint light line round dark bodies, for a
 * dark toolbar.
 */
internal fun DrawScope.drawToolArt(id: String, ink: Color, edge: Color) {
    val k = minOf(size.width, size.height) / 48f
    withTransform({ translate((size.width - 48 * k) / 2, (size.height - 48 * k) / 2); scale(k, k, Offset.Zero) }) {
        when (id) {
            "pen" -> pen(ink, edge)
            "highlighter" -> highlighter(ink)
            "eraser" -> eraser()
            "lasso" -> lasso()
            "shape" -> shapes()
            "text" -> typeKey()
            "tape" -> tapeRoll()
            "sticker" -> starSticker()
            "picture" -> photo()
            "card" -> cards()
            "fill" -> bucket(ink)
            "laser" -> laser(edge)
            "eyedropper" -> dropper(ink)
            else -> when (shelfPen(id)?.substringAfterLast('.')) {
                null -> selectedText()
                "ballpoint" -> ballpoint(ink, edge)
                "pencil" -> pencil(ink)
                "marker", "airbrush" -> marker(ink, edge)
                "brush", "round", "inkwash", "paint", "calligraphy" -> paintbrush(ink, edge, flat = id.endsWith("calligraphy") || id.endsWith("paint"))
                "chalk" -> chalk(ink)
                else -> pen(ink, edge)
            }
        }
    }
}

/** A fountain pen: a two-tone engraved nib, a black grip, a lacquered barrel in the ink's own colour, gold bands and clip. */
private fun DrawScope.pen(ink: Color, edge: Color, across: Boolean = false) = held(12f, 50f, 1.45f, across) {
    val nib = Path().apply {
        moveTo(0f, 0f); cubicTo(0.9f, 4f, 5.6f, 8f, 4.8f, 13f); lineTo(3.9f, 16f); lineTo(-3.9f, 16f); lineTo(-4.8f, 13f); cubicTo(-5.6f, 8f, -0.9f, 4f, 0f, 0f); close()
    }
    drawPath(nib, gold(5f))
    // The steel inlay, the slit and the breather hole.
    val inlay = Path().apply { moveTo(0f, 4.4f); cubicTo(0.8f, 6.6f, 3.4f, 9f, 2.9f, 13f); lineTo(2.4f, 16f); lineTo(-2.4f, 16f); lineTo(-2.9f, 13f); cubicTo(-3.4f, 9f, -0.8f, 6.6f, 0f, 4.4f); close() }
    drawPath(inlay, steel(3.2f))
    drawPath(inlay, rgb(0x7C5210).copy(alpha = 0.7f), style = Stroke(0.35f))
    drawLine(rgb(0x2A1C06), Offset(0f, 1.4f), Offset(0f, 9.4f), 0.55f)
    drawCircle(rgb(0x2A1C06), 1.05f, Offset(0f, 9.8f))
    drawPath(shape(-4.3f, 15.2f, 4.3f, 15.2f, 5.3f, 23.2f, -5.3f, 23.2f), lacquer(rgb(0x20242F), 5.3f))
    seam(15.2f, 4.3f, 1f)
    body(gold(5.7f), 5.7f, 22.6f, 1.5f, 0.5f); body(gold(5.7f), 5.7f, 24.6f, 0.7f, 0.3f)
    // The barrel swells a little, then closes in a dome.
    val barrel = Path().apply {
        moveTo(-5.5f, 25.2f); cubicTo(-6.2f, 31f, -6.1f, 40f, -5.4f, 46.4f); cubicTo(-4.9f, 50f, 4.9f, 50f, 5.4f, 46.4f); cubicTo(6.1f, 40f, 6.2f, 31f, 5.5f, 25.2f); close()
    }
    drawPath(barrel, lacquer(ink, 6.1f))
    seam(25.2f, 5.5f)
    body(gold(6.2f), 6.2f, 33.4f, 0.6f); body(gold(6.2f), 6.2f, 34.7f, 2.2f); body(gold(6.2f), 6.2f, 37.6f, 0.6f)
    seam(38.2f, 6f, 1f)
    clipPath(barrel) { drawOval(Brush.radialGradient(listOf(Color(0x00000000), Color(0x66000000)), Offset(1.2f, 41f), 9f), Offset(-7f, 40f), Size(14f, 11f)) }
    drawPath(barrel, edge, style = Stroke(0.7f))
    // The clip, standing off the barrel with its own small shadow.
    drawLine(Color(0x59000000), Offset(0.9f, 39f), Offset(0.9f, 47f), 1.9f, StrokeCap.Round)
    drawLine(Brush.horizontalGradient(listOf(rgb(0xB07C22), rgb(0xFFF1C2), rgb(0xC9922F)), 0.9f, 2.9f), Offset(1.9f, 38.9f), Offset(1.9f, 47.6f), 1.8f, StrokeCap.Round)
    drawCircle(Brush.radialGradient(listOf(rgb(0xFFF6D6), rgb(0xD39E3C), rgb(0x8A5C14)), Offset(2.4f, 38.4f), 2f), 1.5f, Offset(1.9f, 38.9f))
}

/** A ballpoint: a steel cone with its ball, a ribbed grip, a barrel in the ink's colour, a push button. */
private fun DrawScope.ballpoint(ink: Color, edge: Color) = held(11f, 50f, 1.42f) {
    drawCircle(steel(1f), 0.9f, Offset(0f, 1f)); drawPath(shape(-0.7f, 1.2f, 0.7f, 1.2f, 3.6f, 9.6f, -3.6f, 9.6f), steel(3.6f)); seam(9.4f, 3.6f, 0.9f)
    body(satin(rgb(0x262B37), 4.6f), 4.6f, 9.8f, 11.4f, 1.6f); for (k in 0 until 5) seam(11.2f + k * 2f, 4.6f, 0.8f)
    val barrel = Path().apply { moveTo(-4.7f, 21f); lineTo(4.7f, 21f); cubicTo(5.4f, 28f, 5.3f, 38f, 4.6f, 43f); lineTo(-4.6f, 43f); cubicTo(-5.3f, 38f, -5.4f, 28f, -4.7f, 21f); close() }
    drawPath(barrel, lacquer(ink, 5.3f)); seam(21f, 4.7f); body(steel(5f), 5f, 40.4f, 1.6f, 0.4f); drawPath(barrel, edge, style = Stroke(0.7f))
    body(steel(2.3f), 2.3f, 43f, 6f, 1.2f); seam(43f, 2.3f, 1f)
    drawLine(Color(0x59000000), Offset(0.8f, 33f), Offset(0.8f, 41.6f), 1.7f, StrokeCap.Round); drawLine(steel(3f), Offset(1.7f, 32.6f), Offset(1.7f, 41.8f), 1.6f, StrokeCap.Round)
}

/** A wooden pencil: a lead in its colour, a cut cone of wood, six painted sides, a brass ring and a rubber. */
private fun DrawScope.pencil(ink: Color) = held(12f, 50f, 1.36f) {
    val wood = shape(0f, 0f, 5f, 13.4f, 3.3f, 12.6f, 1.7f, 13.8f, 0f, 12.6f, -1.7f, 13.8f, -3.3f, 12.6f, -5f, 13.4f)
    val coat = shape(-5f, 13.4f, -3.3f, 12.6f, -1.7f, 13.8f, 0f, 12.6f, 1.7f, 13.8f, 3.3f, 12.6f, 5f, 13.4f, 5f, 41f, -5f, 41f)
    drawPath(shape(0f, 0f, 5f, 13.4f, -5f, 13.4f), satin(rgb(0xE2BE8C), 5f)); drawPath(shape(0f, 0f, 1.6f, 4.4f, -1.6f, 4.4f), satin(ink, 1.7f))
    drawPath(coat, ink.shaded(0.05f)); drawPath(shape(-5f, 13.4f, -1.8f, 13.6f, -1.8f, 41f, -5f, 41f), ink.shaded(0.34f)); drawPath(shape(1.8f, 13.6f, 5f, 13.4f, 5f, 41f, 1.8f, 41f), ink.lit(0.22f)); drawRect(Color(0x8CFFFFFF), Offset(2.3f, 15f), Size(0.9f, 26f))
    drawPath(wood, Color(0x14000000), style = Stroke(0.3f)); body(gold(5.3f), 5.3f, 40.6f, 4.2f, 0.4f); seam(41.8f, 5.3f, 0.6f); seam(43.2f, 5.3f, 0.6f); body(satin(rgb(0xE58B93), 4.9f), 4.9f, 44.6f, 5f, 1.8f)
}

/** A marker: a round felt point, a white barrel with a band and an end in the ink's colour. */
private fun DrawScope.marker(ink: Color, edge: Color) = held(15f, 50f, 1.3f) {
    val tip = Path().apply { moveTo(-2.6f, 8f); cubicTo(-2.6f, 2.4f, -1.2f, 0.4f, 0f, 0.4f); cubicTo(1.2f, 0.4f, 2.6f, 2.4f, 2.6f, 8f); close() }
    drawPath(tip, satin(ink, 2.7f)); drawPath(shape(-3.4f, 7.4f, 3.4f, 7.4f, 5.2f, 15f, -5.2f, 15f), satin(rgb(0x2A2F3B), 5.2f)); seam(7.4f, 3.4f, 1f)
    val barrel = Path().apply { moveTo(-6.9f, 15f); lineTo(6.9f, 15f); lineTo(7.2f, 44f); lineTo(-7.2f, 44f); close() }
    drawPath(barrel, lacquer(rgb(0xEDEFF4), 7.2f)); seam(15f, 6.9f); body(satin(ink, 7.1f), 7.1f, 20f, 8f); drawPath(barrel, edge, style = Stroke(0.7f)); body(satin(ink, 7.2f), 7.2f, 41.4f, 8.2f, 2.6f); seam(41.4f, 7.2f, 1f)
}

/** A paintbrush: hair wet with ink, a steel ferrule with two rings, a lacquered handle. [flat] hair ends straight. */
private fun DrawScope.paintbrush(ink: Color, edge: Color, flat: Boolean) = held(12f, 50f, 1.4f) {
    val hair = Path().apply { if (flat) { moveTo(-4.8f, 0.8f); lineTo(4.8f, 0.8f); cubicTo(5f, 6f, 4.4f, 11f, 3.6f, 15f); lineTo(-3.6f, 15f); cubicTo(-4.4f, 11f, -5f, 6f, -4.8f, 0.8f) } else { moveTo(0f, 0f); cubicTo(1f, 4f, 5.6f, 7f, 3.6f, 15f); lineTo(-3.6f, 15f); cubicTo(-5.6f, 7f, -1f, 4f, 0f, 0f) }; close() }
    drawPath(hair, satin(rgb(0x7A5133), 5f)); clipPath(hair) { drawRect(Brush.verticalGradient(0f to ink, 0.55f to ink, 1f to ink.copy(alpha = 0f), startY = 0f, endY = 11f), Offset(-6f, 0f), Size(12f, 11f)); for (k in -3..3) drawLine(Color(0x2E000000), Offset(k * 0.5f, 1f), Offset(k * 1.15f, 15f), 0.35f) }
    drawPath(shape(-3.7f, 14.4f, 3.7f, 14.4f, 3f, 24f, -3f, 24f), steel(3.7f)); seam(16.4f, 3.6f, 0.7f); seam(18f, 3.5f, 0.7f)
    val stick = Path().apply { moveTo(-3f, 24f); lineTo(3f, 24f); cubicTo(4.6f, 30f, 3.6f, 40f, 1.8f, 48.6f); cubicTo(1.2f, 50.4f, -1.2f, 50.4f, -1.8f, 48.6f); cubicTo(-3.6f, 40f, -4.6f, 30f, -3f, 24f); close() }
    drawPath(stick, lacquer(ink.shaded(0.12f), 4f)); seam(24f, 3f, 1.2f); drawPath(stick, edge, style = Stroke(0.7f))
}

/** A stick of chalk with a worn end. */
private fun DrawScope.chalk(ink: Color) = held(12f, 46f, 1.3f) {
    val stick = Path().apply { moveTo(-3.4f, 1.8f); lineTo(1f, 0.2f); lineTo(4.4f, 3f); lineTo(5.2f, 44f); cubicTo(4.4f, 46.4f, -4.4f, 46.4f, -5.2f, 44f); lineTo(-4.8f, 4f); close() }
    drawPath(stick, satin(ink.lit(0.35f), 5.2f)); for (k in 0 until 14) drawCircle(Color(0x26FFFFFF), 0.5f + k % 3 * 0.3f, Offset((k * 37 % 80 - 40) / 10f, 4f + k * 2.9f)); drawPath(shape(-3.4f, 1.8f, 1f, 0.2f, 4.4f, 3f, 0.4f, 5f), ink.lit(0.6f))
}

/** A highlighter: a felt chisel tip wet with ink, a satin black collar, a clear barrel with the ink inside. */
private fun DrawScope.highlighter(ink: Color) = held(14.8f, 50f, 1.32f) {
    val solid = ink.copy(alpha = 1f)
    val tip = shape(-3.4f, 4.6f, 3.4f, 0.4f, 3.7f, 10f, -3.7f, 10f)
    drawPath(tip, satin(solid.shaded(0.08f), 3.8f)); drawPath(tip, satin(solid.shaded(0.08f), 3.8f), style = Stroke(0.9f, join = StrokeJoin.Round))
    drawPath(shape(-3.4f, 4.6f, 3.4f, 0.4f, 3.5f, 2.4f, -3.4f, 6.6f), solid.lit(0.40f))
    val collar = shape(-4.6f, 9f, 4.6f, 9f, 5.4f, 11.6f, 7f, 18.6f, -7f, 18.6f, -5.4f, 11.6f)
    drawPath(collar, satin(rgb(0x2C313E), 7f)); seam(9f, 4.6f, 1.1f)
    body(steel(7.1f), 7.1f, 18.2f, 1f)
    val barrel = Path().apply { moveTo(-7f, 19.2f); lineTo(7f, 19.2f); lineTo(7.3f, 42f); lineTo(-7.3f, 42f); close() }
    drawPath(barrel, lacquer(solid, 7.3f)); seam(19.2f, 7f)
    // The reservoir, seen through the clear plastic.
    drawRoundRect(solid.shaded(0.26f).copy(alpha = 0.55f), Offset(-3.4f, 21.5f), Size(5.2f, 18f), CornerRadius(2.4f))
    drawRoundRect(Color(0x73FFFFFF), Offset(2.4f, 20.6f), Size(1.5f, 20f), CornerRadius(0.7f))
    val end = Path().apply { moveTo(-7.4f, 41.4f); lineTo(7.4f, 41.4f); lineTo(7f, 47.6f); cubicTo(6.6f, 50.4f, -6.6f, 50.4f, -7f, 47.6f); close() }
    drawPath(end, satin(rgb(0x2C313E), 7.4f)); seam(41.4f, 7.4f, 1f)
}

/** A block eraser with one corner worn round, in its printed sleeve; its lit side shows it is a block. */
private fun DrawScope.eraser() = held(20f, 42.5f, 1.12f) {
    val rubber = rgb(0xF6A3B4)
    val face = Path().apply { moveTo(-9f, 19f); lineTo(-9f, 8f); cubicTo(-9f, 3f, -6.5f, 1.6f, -2.5f, 1.8f); lineTo(3.4f, 2.6f); cubicTo(5.4f, 3f, 6f, 4.4f, 6f, 7f); lineTo(6f, 19f); close() }
    val side = Path().apply { moveTo(6f, 19f); lineTo(6f, 7f); cubicTo(6f, 4.4f, 5.4f, 3f, 3.6f, 2.6f); cubicTo(7.4f, 1.6f, 10f, 3f, 10f, 6f); lineTo(10f, 19f); close() }
    drawPath(face, Brush.linearGradient(listOf(rubber.shaded(0.12f), rubber, rubber.lit(0.18f)), Offset(-9f, 4f), Offset(6f, 16f)))
    drawPath(side, Brush.verticalGradient(listOf(rubber.lit(0.30f), rubber.lit(0.62f)), 2f, 16f))
    // Used: a little graphite left on the worn corner.
    drawOval(Brush.radialGradient(listOf(Color(0x40303648), Color.Transparent), Offset(-4.6f, 4.4f), 4.6f), Offset(-9f, 1.8f), Size(9f, 6f))
    fun sleeve(c: Color, y: Float, h: Float) {
        drawRect(Brush.horizontalGradient(listOf(c.shaded(0.22f), c, c.lit(0.06f)), -9.6f, 6.4f), Offset(-9.6f, y), Size(16f, h))
        drawRect(Brush.horizontalGradient(listOf(c.lit(0.45f), c.lit(0.26f)), 6.4f, 10.6f), Offset(6.4f, y), Size(4.2f, h))
    }
    val navy = rgb(0x22367F)
    sleeve(navy, 15.6f, 25.8f)
    sleeve(rgb(0xF6F2E6), 22f, 8.4f)
    for (y in listOf(20.6f, 31.2f)) { drawRect(gold(9.6f), Offset(-9.6f, y), Size(20.2f, 0.8f)) }
    drawRoundRect(navy.copy(alpha = 0.85f), Offset(-6.4f, 25.2f), Size(9.6f, 2f), CornerRadius(1f))
    drawRect(Brush.verticalGradient(listOf(Color(0x59101428), Color.Transparent), 13.8f, 15.6f), Offset(-9f, 14f), Size(19f, 1.6f))
    drawLine(Color(0x80FFFFFF), Offset(6.4f, 15.8f), Offset(6.4f, 41.2f), 0.5f)
}

/** Walks along [path] in steps of [step], giving the place and the way it runs. */
private inline fun along(path: Path, step: Float, draw: (Offset, Offset) -> Unit) {
    val m = PathMeasure().apply { setPath(path, false) }
    var d = step / 2
    while (d < m.length) { draw(m.getPosition(d), m.getTangent(d)); d += step }
}

/** A lasso: a rope of twisted strands, its loop held by a leather wrap. */
private fun DrawScope.lasso() {
    val loop = Path().apply { moveTo(16.5f, 29f); cubicTo(2.5f, 27f, 0.5f, 12f, 15.5f, 7.6f); cubicTo(31f, 3f, 46.5f, 10.5f, 44.4f, 19.6f); cubicTo(42.4f, 28.6f, 27f, 31f, 16.5f, 29f) }
    val tail = Path().apply { moveTo(16.5f, 29f); cubicTo(12f, 34f, 13f, 39f, 19f, 39.6f); cubicTo(26f, 40.4f, 31f, 37.6f, 37f, 42.6f) }
    val hemp = rgb(0xD9AE72)
    for (p in listOf(tail, loop)) withTransform({ translate(1f, 2.2f) }) {
        for (n in 1..SOFT) drawPath(p, Color(0xFF0B1020).copy(alpha = 0.032f), style = Stroke(3f + 4f * n / SOFT, cap = StrokeCap.Round))
    }
    fun rope(p: Path) {
        drawPath(p, hemp.shaded(0.52f), style = Stroke(5.2f, cap = StrokeCap.Round))
        drawPath(p, hemp, style = Stroke(4.4f, cap = StrokeCap.Round))
        // Each strand crosses the rope at a slant: a dark groove, then the light on the strand beside it.
        along(p, 2.1f) { at, t ->
            val n = Offset(-t.y, t.x)
            val a = at + n * 2.2f - t * 1.3f; val b = at - n * 2.2f + t * 1.3f
            drawLine(hemp.shaded(0.50f), a, b, 0.75f, StrokeCap.Round)
            drawLine(hemp.lit(0.62f).copy(alpha = 0.85f), a * 0.72f + b * 0.28f + t * 0.95f, a * 0.34f + b * 0.66f + t * 0.95f, 0.7f, StrokeCap.Round)
        }
        // Light from the upper left along the whole rope.
        withTransform({ translate(-0.7f, -0.9f) }) { drawPath(p, Color(0x38FFF6E0), style = Stroke(1.5f, cap = StrokeCap.Round)) }
        withTransform({ translate(0.9f, 1.1f) }) { drawPath(p, Color(0x2E1A0E02), style = Stroke(1.8f, cap = StrokeCap.Round)) }
    }
    rope(tail); rope(loop)
    // The wrap.
    withTransform({ translate(16f, 30f); rotate(28f, Offset.Zero) }) {
        body(satin(rgb(0x7A3F22), 4.4f), 4.4f, -3.6f, 7.2f, 1.6f)
        for (y in listOf(-1.4f, 1.2f)) drawLine(Color(0x8C2A1206), Offset(-4.2f, y), Offset(4.2f, y - 0.5f), 0.55f)
        drawCircle(Brush.radialGradient(listOf(rgb(0xFFF6D6), rgb(0xD39E3C), rgb(0x7C5210)), Offset(0.6f, -0.6f), 1.7f), 1.3f, Offset(0.2f, 0f))
    }
}

/** A clear acrylic set square standing in front of a polished ball, which shows through it. */
private fun DrawScope.shapes() {
    val c = Offset(29.5f, 17f)
    val coral = rgb(0xF2703F)
    shade(Path().apply { addOval(Rect(Offset(30.5f, 19.5f), 11f)) }, 0.6f, 1f)
    drawCircle(Brush.radialGradient(0f to coral.lit(0.62f), 0.35f to coral.lit(0.12f), 0.75f to coral.shaded(0.18f), 1f to coral.shaded(0.50f), center = c + Offset(-4f, -4.6f), radius = 17.5f), 12f, c)
    drawCircle(Brush.radialGradient(listOf(Color(0x00FFFFFF), Color(0x00FFFFFF), Color(0x59FFD9C2)), c + Offset(-1.6f, -2f), 14f), 12f, c)
    drawOval(Brush.radialGradient(listOf(Color(0xF2FFFFFF), Color(0x00FFFFFF)), c + Offset(-4.8f, -5.6f), 3.6f), c + Offset(-8.4f, -8.8f), Size(7.2f, 6.4f))
    val square = Path().apply {
        fillType = PathFillType.EvenOdd
        moveTo(4.5f, 7f); lineTo(43.5f, 43.5f); lineTo(4.5f, 43.5f); close()
        moveTo(12f, 24.4f); lineTo(24.4f, 36f); lineTo(12f, 36f); close()
    }
    shade(square, 0.8f, 1.8f, blur = 3.4f, strength = 0.20f)
    val blue = rgb(0x3E92E6)
    drawPath(square, Brush.linearGradient(listOf(blue.lit(0.68f).copy(alpha = 0.86f), blue.lit(0.30f).copy(alpha = 0.78f), blue.copy(alpha = 0.86f)), Offset(5f, 9f), Offset(34f, 46f)))
    // A pane of light, then the bevel: bright where it faces the light, dark where it turns away.
    clipPath(square) {
        drawPath(shape(4f, 20f, 4f, 13f, 34f, 43.6f, 27f, 43.6f), Color(0x3DFFFFFF))
        drawPath(square, blue.shaded(0.12f).copy(alpha = 0.80f), style = Stroke(2.2f, join = StrokeJoin.Round))
        withTransform({ translate(0.9f, 0.9f) }) { drawPath(square, Color(0xB8FFFFFF), style = Stroke(0.8f, join = StrokeJoin.Round)) }
    }
    drawPath(square, blue.shaded(0.35f), style = Stroke(0.6f, join = StrokeJoin.Round))
    for (n in 0..12) {
        val long = n % 4 == 0
        drawLine(rgb(0x0E2F57), Offset(8.6f + n * 2.4f, 42.4f), Offset(8.6f + n * 2.4f, if (long) 38.4f else 40.2f), if (long) 0.75f else 0.5f)
    }
}

/** A typewriter key: a chrome ring round a black dish under glass. */
private fun DrawScope.typeKey() {
    val c = Offset(24f, 23f)
    shade(Path().apply { addOval(Rect(c, 19f)) }, 1.2f, 2.8f, blur = 5f, strength = 0.32f)
    drawCircle(ringOf(c, 0x596172, 0xAEB6C4, 0xFFFFFF), 20f, c)
    drawCircle(rgb(0x4B5364), 19.8f, c, style = Stroke(0.5f))
    drawCircle(ringOf(Offset(c.x, c.y), 0xFFFFFF, 0x8C95A5, 0x4B5364), 17f, c)
    drawCircle(Brush.radialGradient(0f to rgb(0x3E4559), 0.55f to rgb(0x202532), 1f to rgb(0x0B0D14), center = c + Offset(2f, 5f), radius = 17f), 15.7f, c)
    val cream = rgb(0xFBF4E2)
    val a = Path().apply { moveTo(16.8f, 31.4f); lineTo(22.9f, 14.2f); lineTo(25.1f, 14.2f); lineTo(31.2f, 31.4f); moveTo(19.4f, 25.2f); lineTo(28.6f, 25.2f) }
    withTransform({ translate(0.4f, 0.8f) }) { drawPath(a, Color(0x99000000), style = Stroke(2.5f, join = StrokeJoin.Miter)) }
    drawPath(a, cream, style = Stroke(2.5f, join = StrokeJoin.Miter))
    for (x in listOf(14.2f, 28.4f)) drawLine(cream, Offset(x, 31.4f), Offset(x + 5.4f, 31.4f), 1.6f)
    // The glass: a crescent of sky at the top, a thread of light at the foot.
    val shine = Path().apply { moveTo(9.6f, 19f); cubicTo(12f, 5.4f, 36f, 5.4f, 38.4f, 19f); cubicTo(31f, 12.6f, 17f, 12.6f, 9.6f, 19f); close() }
    drawPath(shine, Brush.verticalGradient(listOf(Color(0xA6FFFFFF), Color(0x0DFFFFFF)), 8f, 19f))
    drawArc(Color(0x59FFFFFF), 50f, 80f, false, Offset(c.x - 14.4f, c.y - 14.4f), Size(28.8f, 28.8f), style = Stroke(0.7f, cap = StrokeCap.Round))
}

/** A roll of paper tape standing on its edge a little turned, with its end pulled out. */
private fun DrawScope.tapeRoll() {
    val yellow = rgb(0xF3B52F)
    val c = Offset(19.5f, 21f)
    val back = c + Offset(4.6f, 1.6f)
    shade(Path().apply { addOval(Rect(back + Offset(0f, 2f), 17f)) }, 0.6f, 1.6f)
    // The end, lying forward, cut on a serrated edge.
    val end = Path().apply { moveTo(22f, 37.6f); cubicTo(30f, 38.6f, 36f, 39f, 45f, 38f); lineTo(44f, 39.6f); lineTo(45.4f, 41f); lineTo(44.2f, 42.4f); lineTo(45.4f, 43.8f); lineTo(44.2f, 45f); cubicTo(35f, 46f, 26f, 45.4f, 19f, 41f); close() }
    shade(end, 0.4f, 1.2f, blur = 2.4f, strength = 0.2f)
    drawPath(end, Brush.horizontalGradient(0f to yellow.shaded(0.34f), 0.35f to yellow.lit(0.34f), 0.7f to yellow.lit(0.10f), 1f to yellow.lit(0.42f), startX = 20f, endX = 46f))
    // The width of the tape, then the wound face.
    val wall = Path().apply { addOval(Rect(back, 17.6f)); addOval(Rect(c + Offset(2.3f, 0.8f), 17.8f)) }
    drawPath(wall, Brush.linearGradient(listOf(yellow.lit(0.55f), yellow.shaded(0.05f), yellow.shaded(0.42f)), Offset(24f, 3f), Offset(38f, 38f)))
    val face = Path().apply { fillType = PathFillType.EvenOdd; addOval(Rect(c, 18f)); addOval(Rect(c, 7.6f)) }
    drawCircle(rgb(0x5E4526), 8f, c)
    drawCircle(Brush.linearGradient(listOf(rgb(0x3E2C16), rgb(0xB08A5A)), Offset(14f, 14f), Offset(26f, 28f)), 7.6f, c)
    drawPath(face, Brush.sweepGradient(listOf(yellow, yellow.lit(0.42f), yellow, yellow.shaded(0.16f), yellow, yellow.lit(0.60f), yellow, yellow.shaded(0.12f), yellow), c))
    for (n in 0..6) drawCircle(yellow.shaded(0.42f).copy(alpha = if (n % 3 == 0) 0.42f else 0.20f), 10.6f + n * 1.12f, c, style = Stroke(0.35f))
    drawCircle(rgb(0xCFA878), 8.6f, c, style = Stroke(2f)); drawCircle(rgb(0xF0D9B8), 9.4f, c, style = Stroke(0.4f)); drawCircle(rgb(0x7A5A34), 7.6f, c, style = Stroke(0.5f))
    drawCircle(yellow.lit(0.7f), 17.8f, c, style = Stroke(0.5f))
}

private fun star(cx: Float, cy: Float, r: Float, inner: Float) = List(10) { n ->
    val a = -PI / 2 + n * PI / 5
    val d = if (n % 2 == 0) r else r * inner
    Offset(cx + (d * cos(a)).toFloat(), cy + (d * sin(a)).toFloat())
}

/** A star cut in facets like foil, on a white sticker. */
private fun DrawScope.starSticker() {
    val at = Offset(24f, 25f)
    val pts = star(at.x, at.y, 18.5f, 0.50f)
    val whole = Path().apply { pts.forEachIndexed { n, p -> if (n == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
    withTransform({ translate(0.8f, 2f) }) { for (n in 1..SOFT) drawPath(whole, Color(0xFF0B1020).copy(alpha = 0.034f), style = Stroke(5f + 4.5f * n / SOFT, join = StrokeJoin.Round)) }
    drawPath(whole, rgb(0xD9DEE8), style = Stroke(6.4f, join = StrokeJoin.Round))
    drawPath(whole, Color.White, style = Stroke(5.8f, join = StrokeJoin.Round))
    val base = rgb(0xF6B02A)
    for (n in 0 until 10) {
        val a = pts[n]; val b = pts[(n + 1) % 10]
        // How far this facet turns to the light at the upper left.
        val mid = (a + b) / 2f - at
        val side = if (n % 2 == 0) 1f else -1f
        val turn = ((-mid.x * 0.7f - mid.y) / 16f + side * 0.55f).coerceIn(-1f, 1f)
        val tone = if (turn > 0) base.lit(turn * 0.72f) else lerp(base, rgb(0xA85A08), -turn * 0.85f)
        val f = shape(at.x, at.y, a.x, a.y, b.x, b.y)
        drawPath(f, Brush.linearGradient(listOf(tone, tone.lit(0.10f)), at, a)); drawPath(f, tone, style = Stroke(0.25f))
    }
}

private fun DrawScope.sheet(x: Float, y: Float, w: Float, h: Float, r: Float, top: Color, foot: Color) {
    val p = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(x, y, x + w, y + h), CornerRadius(r))) }
    shade(p, 0.9f, 1.8f, blur = 3.6f, strength = 0.24f)
    drawPath(p, Brush.linearGradient(listOf(top, foot), Offset(x, y), Offset(x + w, y + h)))
    drawPath(p, Color(0x33283250), style = Stroke(0.4f))
}

private fun DrawScope.photo() {
    rotate(9f, Offset(24f, 24f)) { sheet(8f, 5f, 34f, 38f, 1.6f, rgb(0xF2EFE8), rgb(0xD9D5CB)) }
    rotate(-6f, Offset(24f, 24f)) {
        sheet(6f, 4f, 35f, 39.5f, 1.6f, Color.White, rgb(0xE8E6E1))
        val r = Rect(9f, 7f, 38f, 34.5f)
        clipPath(Path().apply { addRect(r) }) {
            drawRect(Brush.verticalGradient(0f to rgb(0x2F6FC0), 0.55f to rgb(0x9CCBEE), 0.8f to rgb(0xFCE3BE), startY = 7f, endY = 32f), r.topLeft, r.size)
            drawCircle(Brush.radialGradient(listOf(Color.White, rgb(0xFFE08A), Color(0x00FFE08A)), Offset(30f, 18f), 6.5f), 6.5f, Offset(30f, 18f))
            drawPath(shape(5f, 36f, 13f, 22f, 17f, 25f, 22f, 16.6f, 32f, 28f, 42f, 36f), Brush.verticalGradient(listOf(rgb(0x8FA5C4), rgb(0x5C779E)), 16f, 34f))
            drawPath(shape(19.2f, 21.4f, 22f, 16.6f, 25.4f, 20.5f, 23.4f, 20f, 22f, 22.2f), Color(0xE6FFFFFF))
            drawPath(shape(5f, 36f, 9f, 28.4f, 18f, 31f, 28f, 26.4f, 42f, 32f, 42f, 36f), Brush.verticalGradient(listOf(rgb(0x3F7D62), rgb(0x173F34)), 26f, 35f))
            drawPath(shape(9f, 7f, 23f, 7f, 9f, 27f), Color(0x2EFFFFFF))
        }
        drawRect(Color(0x40101828), r.topLeft, r.size, style = Stroke(0.5f))
    }
}

private fun DrawScope.cards() {
    rotate(-15f, Offset(24f, 26f)) { sheet(6f, 11.5f, 36f, 25f, 2.6f, rgb(0xFFD36B), rgb(0xE9A528)) }
    rotate(-4f, Offset(24f, 26f)) { sheet(6f, 12f, 36f, 25f, 2.6f, rgb(0x9CC6F5), rgb(0x5E97DA)) }
    rotate(8f, Offset(24f, 26f)) {
        sheet(6f, 12f, 36f, 25f, 2.6f, Color.White, rgb(0xEBEBE6))
        drawLine(rgb(0xDE5B5B), Offset(6.4f, 18.8f), Offset(41.6f, 18.8f), 0.9f)
        for (n in 0..3) drawLine(rgb(0xA9C3E4), Offset(6.4f, 22.8f + n * 3.6f), Offset(41.6f, 22.8f + n * 3.6f), 0.6f)
        drawLine(rgb(0x28314A), Offset(9.4f, 16.2f), Offset(23f, 16.2f), 1.7f, StrokeCap.Round)
        for ((n, w) in listOf(26f, 19f).withIndex()) drawLine(rgb(0x4B5777), Offset(9.4f, 24.8f + n * 3.8f), Offset(9.4f + w, 24.8f + n * 3.8f), 1.1f, StrokeCap.Round)
    }
}

private fun DrawScope.bucket(ink: Color) = rotate(-9f, Offset(24f, 26f)) {
    val paint = ink.copy(alpha = 1f)
    val can = Path().apply { moveTo(8f, 17f); lineTo(40f, 17f); lineTo(36.8f, 40.6f); cubicTo(31f, 44.8f, 17f, 44.8f, 11.2f, 40.6f); close() }
    shade(can, 1.6f, 2f, blur = 5f)
    // The wire handle, behind, with its wooden grip.
    drawArc(rgb(0x6B7385), 180f, 180f, false, Offset(8.6f, 1.4f), Size(30.8f, 32f), style = Stroke(1.5f))
    drawArc(Color(0xB3FFFFFF), 190f, 60f, false, Offset(8.3f, 1.1f), Size(31.4f, 32f), style = Stroke(0.4f))
    drawArc(rgb(0x9A5F2C), 246f, 48f, false, Offset(8.6f, 1.4f), Size(30.8f, 32f), style = Stroke(3.6f, cap = StrokeCap.Round))
    drawArc(rgb(0xD79A5B), 246f, 40f, false, Offset(8.4f, 0.9f), Size(30.8f, 32f), style = Stroke(1.1f, cap = StrokeCap.Round))
    val tin = Brush.horizontalGradient(0f to rgb(0x5C6475), 0.06f to rgb(0xAEB6C4), 0.16f to rgb(0x7C8596), 0.30f to rgb(0xFFFFFF), 0.38f to rgb(0xE6EAF0), 0.62f to rgb(0x9AA3B2), 0.86f to rgb(0x555D6E), 0.95f to rgb(0x98A1B0), 1f to rgb(0x5C6475), startX = 8f, endX = 40f)
    drawPath(can, tin)
    clipPath(can) { for (y in listOf(26f, 37.4f)) { drawArc(Color(0x59202838), 0f, 180f, false, Offset(7f, y - 5f), Size(34f, 9f), style = Stroke(0.7f)); drawArc(Color(0x8CFFFFFF), 0f, 180f, false, Offset(7f, y - 4.2f), Size(34f, 9f), style = Stroke(0.5f)) } }
    val run = Path().apply { moveTo(8f, 17f); cubicTo(8.4f, 25f, 12.6f, 26f, 13f, 21.6f); cubicTo(13.4f, 33.6f, 19.4f, 33.8f, 19.6f, 23f); cubicTo(21.6f, 28.6f, 25.4f, 27f, 25.8f, 22f); lineTo(40f, 17f); close() }
    drawPath(run, Brush.horizontalGradient(0f to paint.shaded(0.38f), 0.10f to paint, 0.27f to paint.lit(0.62f), 0.33f to paint.lit(0.12f), 0.60f to paint.shaded(0.12f), 1f to paint.shaded(0.40f), startX = 8f, endX = 40f))
    drawOval(Brush.horizontalGradient(listOf(rgb(0x6B7385), Color.White, rgb(0x8C95A5), rgb(0x4B5364)), 7f, 41f), Offset(7.2f, 11.2f), Size(33.6f, 11.6f))
    drawOval(Brush.linearGradient(listOf(paint.shaded(0.40f), paint, paint.lit(0.18f)), Offset(10f, 12f), Offset(34f, 23f)), Offset(8.8f, 12.4f), Size(30.4f, 9.2f))
    drawArc(paint.lit(0.70f), 100f, 62f, false, Offset(11.6f, 13.6f), Size(24.8f, 6.8f), style = Stroke(0.9f, cap = StrokeCap.Round))
}

private fun DrawScope.laser(edge: Color) {
    val red = rgb(0xFF2D2D)
    held(10f, 49f, 1.45f) {
        withTransform({ translate(0f, 5f) }) {
            body(gold(3f), 3f, 0f, 3f, 0.8f)
            drawPath(shape(-3f, 2.4f, 3f, 2.4f, 4.7f, 7.6f, -4.7f, 7.6f), steel(4.7f)); seam(2.4f, 3f, 0.8f)
            body(lacquer(rgb(0x23262F), 4.9f), 4.9f, 7.4f, 36f, 2.6f); seam(7.4f, 4.9f, 1.2f)
            // The knurled grip.
            for (n in 0..5) { val y = 10.4f + n * 1.15f; drawLine(Color(0x99000000), Offset(-4.8f, y), Offset(4.8f, y), 0.5f); drawLine(Color(0x33FFFFFF), Offset(-4.8f, y + 0.5f), Offset(4.8f, y + 0.5f), 0.3f) }
            body(steel(5f), 5f, 18.6f, 1f)
            drawRoundRect(Color(0x99000000), Offset(-1.3f, 22f), Size(4.6f, 7.4f), CornerRadius(2.3f))
            drawRoundRect(Brush.verticalGradient(listOf(rgb(0xFF8A7A), red, rgb(0x9B0F16)), 22.4f, 29f), Offset(-0.9f, 22.4f), Size(3.8f, 6.6f), CornerRadius(1.9f))
            body(steel(5f), 5f, 40f, 1f)
            drawRoundRect(edge, Offset(-4.9f, 7.4f), Size(9.8f, 36f), CornerRadius(2.6f), style = Stroke(0.6f))
        }
    }
    val at = Offset(24f, 6f)
    drawCircle(Brush.radialGradient(0f to red.copy(alpha = 0.95f), 0.25f to red.copy(alpha = 0.55f), 0.6f to red.copy(alpha = 0.16f), 1f to red.copy(alpha = 0f), center = at, radius = 8.5f), 8.5f, at)
    drawCircle(Brush.radialGradient(listOf(Color.White, rgb(0xFFC4BC), Color(0x00FFC4BC)), at, 2.8f), 2.8f, at)
}

private fun DrawScope.dropper(ink: Color) = held(13f, 48.6f, 1.35f) {
    val liquid = ink.copy(alpha = 1f)
    val glass = Path().apply { moveTo(-0.8f, 0.4f); lineTo(0.8f, 0.4f); cubicTo(1.2f, 6f, 1.6f, 8f, 4.2f, 11.6f); lineTo(4.2f, 28f); lineTo(-4.2f, 28f); lineTo(-4.2f, 11.6f); cubicTo(-1.6f, 8f, -1.2f, 6f, -0.8f, 0.4f); close() }
    drawPath(glass, Brush.horizontalGradient(listOf(rgb(0x9DB6CF), rgb(0xE6F0F9), rgb(0xF7FBFF), rgb(0xB4C9DD)), -4.2f, 4.2f))
    clipPath(glass) {
        drawRect(satin(liquid, 4.2f), Offset(-5f, 0f), Size(10f, 18f))
        drawOval(liquid.lit(0.42f), Offset(-4.2f, 16.8f), Size(8.4f, 2.4f))
        drawRoundRect(Color(0xD9FFFFFF), Offset(1.3f, 11.4f), Size(1.1f, 15.4f), CornerRadius(0.5f))
        drawRect(Color(0x40FFFFFF), Offset(-3.6f, 12f), Size(0.6f, 15f))
    }
    drawPath(glass, rgb(0x6B84A2), style = Stroke(0.6f, join = StrokeJoin.Round))
    body(gold(5.4f), 5.4f, 26.6f, 1.2f, 0.4f); body(gold(5.4f), 5.4f, 28.2f, 2.2f, 0.5f)
    val bulb = Path().apply { moveTo(-4.4f, 30.2f); cubicTo(-7.4f, 35f, -6.6f, 48f, 0f, 48.4f); cubicTo(6.6f, 48f, 7.4f, 35f, 4.4f, 30.2f); close() }
    drawPath(bulb, satin(rgb(0x8E2136), 6.6f)); seam(30.2f, 4.4f)
    drawOval(Brush.radialGradient(listOf(Color(0x8CFFFFFF), Color(0x00FFFFFF)), Offset(2.4f, 39f), 4.4f), Offset(0.6f, 33f), Size(3.8f, 12f))
}

/** A slip of paper with some of its words selected and one corner turned up. */
private fun DrawScope.selectedText() {
    val slip = Path().apply { moveTo(9f, 4f); lineTo(32f, 4f); lineTo(40f, 12f); lineTo(40f, 41f); cubicTo(40f, 42.4f, 39.4f, 43f, 38f, 43f); lineTo(9f, 43f); cubicTo(7.6f, 43f, 7f, 42.4f, 7f, 41f); lineTo(7f, 6f); cubicTo(7f, 4.6f, 7.6f, 4f, 9f, 4f); close() }
    shade(slip, 1f, 2f)
    drawPath(slip, Brush.linearGradient(listOf(Color.White, rgb(0xE9E9E4)), Offset(7f, 4f), Offset(40f, 43f)))
    drawPath(slip, Color(0x33283250), style = Stroke(0.4f))
    drawPath(shape(32.6f, 5f, 32f, 12.6f, 40f, 12.6f), Color(0x26101828))
    drawPath(shape(32f, 4f, 32f, 12f, 40f, 12f), Brush.linearGradient(listOf(rgb(0xF7F7F4), rgb(0xC9CBD0)), Offset(33f, 11f), Offset(37f, 7f)))
    drawRoundRect(rgb(0x9CC4FF), Offset(10f, 17.4f), Size(22.4f, 8.2f), CornerRadius(1f))
    for ((n, w) in listOf(16f, 19.4f, 24.6f, 13f).withIndex()) drawLine(rgb(0x3C465E), Offset(12f, 12.4f + n * 9.1f), Offset(12f + w, 12.4f + n * 9.1f), 1.9f, StrokeCap.Round)
    drawLine(rgb(0x2458CC), Offset(33.2f, 15.6f), Offset(33.2f, 27.2f), 1.3f)
    drawCircle(rgb(0x2458CC), 1.9f, Offset(33.2f, 28.4f))
}

/** The pen by itself, for the logo. */
internal object PenPicture {
    fun DrawScope.draw(ink: Color) = pen(ink, Color(0x40101828), across = true)
}
