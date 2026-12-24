package app.anotelly.core.ui

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asSkiaPath
import app.anotelly.core.model.format.OutlineCodec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathVerb
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface

private val typefaces = HashMap<String, Typeface>()

internal actual fun textPath(fontKey: String, font: ByteArray, text: String, size: Float): Path {
    val face = synchronized(typefaces) {
        typefaces.getOrPut(fontKey) { checkNotNull(FontMgr.default.makeFromData(Data.makeFromBytes(font))) { "Bad font" } }
    }
    val skFont = Font(face, size).apply { hinting = FontHinting.NONE; isSubpixel = true; isLinearMetrics = true }
    val line = TextLine.make(text, skFont)
    val glyphs = line.glyphs
    val positions = line.positions
    val out = PathBuilder()
    for (i in glyphs.indices) {
        val glyph = skFont.getPath(glyphs[i]) ?: continue
        out.addPath(glyph, positions[2 * i], positions[2 * i + 1])
    }
    return out.detach().asComposePath()
}

// Read from Skia itself: Compose's path iterator only works once a window or scene exists.
internal actual fun forEachSegment(path: Path, emit: (Byte, FloatArray) -> Unit) {
    for (s in path.asSkiaPath()) {
        if (s == null) continue
        when (s.verb) {
            PathVerb.MOVE -> emit(OutlineCodec.MOVE, floatArrayOf(s.p0!!.x, s.p0!!.y))
            PathVerb.LINE -> emit(OutlineCodec.LINE, floatArrayOf(s.p1!!.x, s.p1!!.y))
            // Fonts have no conics; one would be drawn as the quadratic with the same points.
            PathVerb.QUAD, PathVerb.CONIC -> emit(OutlineCodec.QUAD, floatArrayOf(s.p1!!.x, s.p1!!.y, s.p2!!.x, s.p2!!.y))
            PathVerb.CUBIC -> emit(OutlineCodec.CUBIC, floatArrayOf(s.p1!!.x, s.p1!!.y, s.p2!!.x, s.p2!!.y, s.p3!!.x, s.p3!!.y))
            PathVerb.CLOSE -> emit(OutlineCodec.CLOSE, FloatArray(0))
            else -> Unit
        }
    }
}

internal actual fun resourceBytes(path: String): ByteArray =
    checkNotNull(Marker::class.java.classLoader?.getResourceAsStream(path)) { "Missing resource $path" }.use { it.readBytes() }

private class Marker
