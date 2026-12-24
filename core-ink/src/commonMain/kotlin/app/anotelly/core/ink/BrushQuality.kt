package app.anotelly.core.ink

/**
 * How sharp textured brushes and ink pens are rendered on screen (Android). It never changes what
 * is stored or exported: only how many pixels are computed.
 */
enum class BrushQuality(
    val label: String,
    /** Resolution of the live stamp stroke, as a fraction of the screen's. */
    val liveStampScale: Float,
    /** Resolution of the live ink-pen stroke (thin lines suffer more from being scaled up). */
    val liveInkScale: Float,
    /** Resolution of finished stamp strokes. */
    val dryScale: Float,
    val detail: String,
) {
    High("High", 1f, 1f, 1f, "Every screen pixel, while you draw and afterwards. Best looking; large soft brushes may lag on slower devices."),
    Balanced("Balanced", 0.75f, 1f, 1f, "Textured brushes are drawn a little coarser while the pen is down and sharpen when you lift it. Pens are always sharp."),
    Fast("Fast", 0.5f, 0.75f, 0.7f, "Half resolution while drawing and softer finished brush strokes. Use it if drawing lags.");

    companion object {
        val Default = Balanced
        fun fromName(name: String?): BrushQuality = entries.firstOrNull { it.name == name } ?: Default
    }
}

/** In-app explanation of the Brush quality setting. */
const val BRUSH_QUALITY_HELP =
    "Controls how finely textured brushes and the writing pens are drawn on this screen. Your notes are stored the same way " +
        "at every quality, and exports are always full quality, so you can change this at any time."

/**
 * How the stroke under the pen is drawn on Android. Auto uses the low-latency front-buffer layer
 * where the device has one (Android 10 and newer). Compatibility always uses Jetpack Ink's own
 * live drawing, which is slower to start but has no extra layer, and is the fallback if the
 * front-buffer layer misbehaves on a device. Finished strokes look the same in both.
 */
enum class LiveDrawing(val label: String, val detail: String) {
    Auto("Auto", "Fastest: the pen line is drawn on a low-latency layer above the page where the device supports it."),
    Compatibility("Compatibility", "The pen line is drawn by Jetpack Ink and looks a little plainer while the pen is down; the finished stroke is the same. Use it if the line lags, flickers or goes missing.");

    companion object {
        val Default = Auto
        fun fromName(name: String?): LiveDrawing = entries.firstOrNull { it.name == name } ?: Default
    }
}
