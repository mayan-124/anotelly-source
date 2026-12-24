package app.anotelly.windows

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.PressureCurve
import app.anotelly.windows.ink.InkController
import java.util.prefs.Preferences
import kotlin.math.pow

/**
 * The spike's pen settings, saved between runs. The curve is the shared core-ink
 * [PressureCurve]; strokes keep raw pressure, so a new curve restyles every stroke.
 */
class PenSettings(private val ink: InkController, private val prefs: Preferences) {
    /** 0..1 slider; 0.5 = linear. Maps to exponents 1/3..3 on a log scale. */
    private val curveState = mutableFloatStateOf(prefs.getFloat(KEY_CURVE, 0.5f))
    var curveSliderPosition: Float
        get() = curveState.floatValue
        set(v) { curveState.floatValue = v; prefs.putFloat(KEY_CURVE, v); apply() }
    val curveExponent get() = exponentFor(curveSliderPosition)

    private val widthState = mutableFloatStateOf(prefs.getFloat(KEY_WIDTH, 2.4f))
    var width: Float
        get() = widthState.floatValue
        set(v) { widthState.floatValue = v; prefs.putFloat(KEY_WIDTH, v); apply() }

    private val smoothState = mutableFloatStateOf(prefs.getFloat(KEY_SMOOTH, 0.4f))
    var streamline: Float
        get() = smoothState.floatValue
        set(v) { smoothState.floatValue = v; prefs.putFloat(KEY_SMOOTH, v); apply() }

    /** Mouse fallback: Compose mouse events draw, with pressure simulated from speed (core-ink). */
    private val mouseState = mutableStateOf(prefs.getBoolean(KEY_MOUSE, true))
    var mouseDraws: Boolean
        get() = mouseState.value
        set(v) { mouseState.value = v; prefs.putBoolean(KEY_MOUSE, v) }

    /** Holding the pen's side button while touching down erases instead of drawing. */
    private val barrelState = mutableStateOf(prefs.getBoolean(KEY_BARREL_ERASES, true))
    var sideButtonErases: Boolean
        get() = barrelState.value
        set(v) { barrelState.value = v; prefs.putBoolean(KEY_BARREL_ERASES, v); apply() }

    /** Latest pen pressure, for the curve preview. Polled from the stats, not pushed. */
    var lastPressure by mutableStateOf<Float?>(null)

    init { apply() }

    private fun apply() {
        ink.curve = PressureCurve(curveExponent)
        ink.baseWidth = width
        ink.streamline = streamline
        ink.barrelErases = sideButtonErases
        ink.invalidatePaths()
    }

    companion object {
        fun exponentFor(position: Float): Float = 3f.pow(2f * position.coerceIn(0f, 1f) - 1f)
        private const val KEY_CURVE = "curve"
        private const val KEY_WIDTH = "width"
        private const val KEY_SMOOTH = "smoothing"
        private const val KEY_MOUSE = "mouseDraws"
        private const val KEY_BARREL_ERASES = "sideButtonErases"
    }
}
