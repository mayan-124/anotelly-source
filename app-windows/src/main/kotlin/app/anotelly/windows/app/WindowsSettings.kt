package app.anotelly.windows.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.ui.AppState
import kotlin.math.pow

/** Which pen API the app listens to. */
enum class InputMode(val id: String, val label: String, val detail: String) {
    Auto(
        "auto", "Automatic",
        "Windows Ink first. If Windows Ink sees no pen but Wintab does (tablet driver with Windows Ink off), Wintab is used.",
    ),
    WindowsInk("windowsInk", "Windows Ink", "Only the Windows pointer API. Needs the tablet driver's Windows Ink option on."),
    Wintab("wintab", "Wintab", "Only Wintab, from the tablet driver. Use it when the driver has Windows Ink off."),
    MouseOnly("mouse", "Mouse only", "Ignore pen data. A pen still works as a mouse, without pressure."),
    ;

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Auto
    }
}

/**
 * Settings that only the Windows app has, saved in the notebook database's settings table next
 * to the shared ones. Whether the mouse draws is the shared "finger draws" setting
 * ([AppState.fingerDraws]; on Windows it defaults to on).
 */
@Stable
class WindowsSettings(private val app: AppState) {
    var inputMode by mutableStateOf(InputMode.Auto)
        private set

    /** 0..1 slider; 0.5 = linear. Maps to exponents 1/3..3 on a log scale (as in the spike). */
    private val curveState = mutableFloatStateOf(0.5f)
    val curvePosition: Float get() = curveState.floatValue
    val curve: PressureCurve get() = PressureCurve(exponentFor(curvePosition))

    /** How much pressure changes stroke width: 0 = not at all, 1 = the brush's range (default), up to 1.5. */
    private val strengthState = mutableFloatStateOf(PressureStrength.DEFAULT)
    val strength: Float get() = strengthState.floatValue

    /** Touching down with the pen's side (barrel) button held erases. */
    var sideButtonErases by mutableStateOf(true)
        private set

    /** With [sideButtonErases] off: holding the side button draws with the previously picked pen. */
    var sideButtonPreviousPen by mutableStateOf(false)
        private set

    /** With [sideButtonErases] off: touching down with the side button picks a colour from the page. */
    var sideButtonPicksColor by mutableStateOf(false)
        private set

    /** Live smoothing ("streamline"), 0 = off. */
    private val smoothingState = mutableFloatStateOf(0.4f)
    val smoothing: Float get() = smoothingState.floatValue

    /** Show the pen status pill ("Pen: Auto: waiting for the pen...") on the page. Off by default. */
    var penStatusPill by mutableStateOf(false)
        private set

    /** Shows the pen debug overlay (values, rates, latency) on the writing screen. */
    var debugOverlay by mutableStateOf(false)
        private set

    suspend fun load() {
        val v = app.onStore { KEYS.associateWith { getSetting(it) } }
        inputMode = InputMode.fromId(v[INPUT])
        v[CURVE]?.toFloatOrNull()?.let { curveState.floatValue = it.coerceIn(0f, 1f) }
        v[SIDE_BUTTON]?.let { sideButtonErases = it.toBoolean() }
        v[SIDE_PREVIOUS]?.let { sideButtonPreviousPen = it.toBoolean() }
        v[SIDE_PICKS]?.let { sideButtonPicksColor = it.toBoolean() }
        v[STRENGTH]?.toFloatOrNull()?.let { strengthState.floatValue = it.coerceIn(0f, PressureStrength.MAX) }
        v[SMOOTHING]?.toFloatOrNull()?.let { smoothingState.floatValue = it.coerceIn(0f, 0.9f) }
        v[DEBUG]?.let { debugOverlay = it.toBoolean() }
        penStatusPill = v[STATUS_PILL] == "true"
    }

    private fun save(key: String, value: String) = app.launch { app.onStore { putSetting(key, value) } }

    fun updateInputMode(v: InputMode) { inputMode = v; save(INPUT, v.id) }
    fun updateCurvePosition(v: Float) { curveState.floatValue = v.coerceIn(0f, 1f); save(CURVE, curvePosition.toString()) }
    fun updateStrength(v: Float) { strengthState.floatValue = v.coerceIn(0f, PressureStrength.MAX); save(STRENGTH, strength.toString()) }
    fun updateSideButtonErases(v: Boolean) { sideButtonErases = v; save(SIDE_BUTTON, v.toString()) }
    fun updateSideButtonPreviousPen(v: Boolean) {
        sideButtonPreviousPen = v; save(SIDE_PREVIOUS, v.toString())
        // The button does one thing at a time.
        if (v && sideButtonPicksColor) updateSideButtonPicksColor(false)
    }
    fun updateSideButtonPicksColor(v: Boolean) {
        sideButtonPicksColor = v; save(SIDE_PICKS, v.toString())
        if (v && sideButtonPreviousPen) updateSideButtonPreviousPen(false)
    }
    fun updateSmoothing(v: Float) { smoothingState.floatValue = v.coerceIn(0f, 0.9f); save(SMOOTHING, smoothing.toString()) }
    fun updatePenStatusPill(v: Boolean) { penStatusPill = v; save(STATUS_PILL, v.toString()) }
    fun updateDebugOverlay(v: Boolean) { debugOverlay = v; save(DEBUG, v.toString()) }

    companion object {
        fun exponentFor(position: Float): Float = 3f.pow(2f * position.coerceIn(0f, 1f) - 1f)

        const val INPUT = "win.input"
        const val CURVE = "win.pressureCurve"
        const val SIDE_BUTTON = "win.sideButtonErases"
        const val SIDE_PREVIOUS = "win.sideButtonPreviousPen"
        const val SMOOTHING = "win.smoothing"
        const val SIDE_PICKS = "win.sideButtonPicksColor"
        const val DEBUG = "win.debugOverlay"
        const val STATUS_PILL = "win.penStatusPill"
        const val STRENGTH = "win.pressureStrength"
        val KEYS = listOf(INPUT, CURVE, SIDE_BUTTON, SIDE_PREVIOUS, SMOOTHING, DEBUG, STRENGTH, SIDE_PICKS, STATUS_PILL)
    }
}
