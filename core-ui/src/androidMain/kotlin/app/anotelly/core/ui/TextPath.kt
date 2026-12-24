package app.anotelly.core.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathSegment
import app.anotelly.core.model.format.OutlineCodec
import androidx.compose.ui.graphics.asComposePath
import java.io.File

private val typefaces = HashMap<String, Typeface>()

internal actual fun textPath(fontKey: String, font: ByteArray, text: String, size: Float): Path {
    val face = synchronized(typefaces) {
        typefaces.getOrPut(fontKey) {
            // Typeface loads from files only (API 26); the temp directory is the app's cache.
            val file = File.createTempFile("font", ".ttf")
            try {
                file.writeBytes(font)
                Typeface.createFromFile(file)
            } finally {
                file.delete()
            }
        }
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face
        textSize = size
        hinting = Paint.HINTING_OFF
    }
    val out = android.graphics.Path()
    paint.getTextPath(text, 0, text.length, 0f, 0f, out)
    return out.asComposePath()
}

internal actual fun forEachSegment(path: Path, emit: (Byte, FloatArray) -> Unit) {
    val segments = path.iterator()
    val p = FloatArray(8)
    while (segments.hasNext()) {
        // Each segment's first point repeats the previous end, except for Move.
        when (segments.next(p)) {
            PathSegment.Type.Move -> emit(OutlineCodec.MOVE, p.copyOfRange(0, 2))
            PathSegment.Type.Line -> emit(OutlineCodec.LINE, p.copyOfRange(2, 4))
            PathSegment.Type.Quadratic -> emit(OutlineCodec.QUAD, p.copyOfRange(2, 6))
            PathSegment.Type.Cubic -> emit(OutlineCodec.CUBIC, p.copyOfRange(2, 8))
            PathSegment.Type.Close -> emit(OutlineCodec.CLOSE, FloatArray(0))
            else -> Unit
        }
    }
}

internal actual fun resourceBytes(path: String): ByteArray =
    checkNotNull(Marker::class.java.classLoader?.getResourceAsStream(path)) { "Missing resource $path" }.use { it.readBytes() }

private class Marker
