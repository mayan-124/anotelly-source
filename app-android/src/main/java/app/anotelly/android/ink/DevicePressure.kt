package app.anotelly.android.ink

import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength

/**
 * The device-wide pressure settings (Settings, Input), read wherever strokes are drawn: Jetpack Ink
 * brushes, the engine layers and export. Set from the app settings; strokes keep raw pressure.
 */
object DevicePressure {
    @Volatile var curve: PressureCurve = PressureCurve.Linear
    @Volatile var strength: Float = PressureStrength.DEFAULT
}
