package app.anotelly.android.ink

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.ui.StampPainter
import kotlin.math.abs
import kotlin.math.sqrt

/** Stamp strokes for the shared UI (brush preview, lasso drag, card faces). */
class AndroidStampPainter : StampPainter {
    private val dry = DryStrokes(app.anotelly.core.ink.BrushQuality.High) {}

    override fun draw(scope: DrawScope, stroke: Stroke) {
        val canvas = scope.drawContext.canvas.nativeCanvas
        // A new budget per stroke: these strokes have no later frame to catch up in.
        dry.beginFrame()
        dry.draw(canvas, stroke, scale(scope), EVERYWHERE)
        dry.endFrame()
    }

    /** Pixels per unit of the Compose transform (the canvas matrix is not readable in new APIs). */
    private fun scale(scope: DrawScope): Float {
        @Suppress("DEPRECATION")
        val m = android.graphics.Matrix().also { scope.drawContext.canvas.nativeCanvas.getMatrix(it) }
        val v = FloatArray(9).also { m.getValues(it) }
        return sqrt(abs(v[0] * v[4] - v[1] * v[3])).coerceIn(0.5f, 12f)
    }

    private companion object {
        val EVERYWHERE = Rect(-1e6f, -1e6f, 1e6f, 1e6f)
    }
}
