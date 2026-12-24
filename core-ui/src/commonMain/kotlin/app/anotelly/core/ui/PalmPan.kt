package app.anotelly.core.ui

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Takes back a finger pan that was only a resting palm. The input layer calls every pan shorter than 0.3 s "cut short": that is right
 * when the pen arrives, but a quick flick or a quick pinch is just as short. So when the finger was lifted by itself, a pan that really
 * went somewhere stays, and the glide goes on from there; only a tiny slip is taken back.
 */
class PalmPan(private val viewport: Viewport, private val slopPx: Float) {
    private var from: FloatArray? = null

    fun begin() { from = floatArrayOf(viewport.scale, viewport.offsetX, viewport.offsetY) }

    /** [cutShort]: the input layer's word. [lifted]: the fingers left the screen by themselves; false when a pen or the system ended the pan. */
    fun end(cutShort: Boolean, lifted: Boolean) {
        val f = from ?: return
        from = null
        if (!cutShort) return
        val went = hypot(viewport.offsetX - f[1], viewport.offsetY - f[2]) > slopPx || abs(viewport.scale / f[0] - 1f) > 0.02f
        if (!(lifted && went)) viewport.setTransform(f[0], f[1], f[2])
    }
}
