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
    High("High", 1f, 1f, 1f, "Best looking. May lag on slow devices."),
    Balanced("Balanced", 0.75f, 1f, 1f, "Brushes sharpen when you lift the pen."),
    Fast("Fast", 0.5f, 0.75f, 0.7f, "Softer look. Use it if drawing lags.");

    companion object {
        val Default = Balanced
        fun fromName(name: String?): BrushQuality = entries.firstOrNull { it.name == name } ?: Default
    }
}

/** In-app explanation of the Brush quality setting. */
const val BRUSH_QUALITY_HELP =
    "Changes the screen only, not your notes."

/**
 * How the stroke under the pen is drawn on Android. Auto uses the low-latency front-buffer layer
 * where the device has one (Android 10 and newer). Compatibility always uses Jetpack Ink's own
 * live drawing, which is slower to start but has no extra layer, and is the fallback if the
 * front-buffer layer misbehaves on a device. Finished strokes look the same in both.
 */
enum class LiveDrawing(val label: String, val detail: String) {
    Auto("Auto", "Fastest pen line on tablets. Phones draw it as in Compatibility."),
    Compatibility("Compatibility", "Use it if the pen line lags or flickers.");

    /**
     * The app's own front-buffered layer is used only on a screen at least [TABLET_WIDTH_DP] wide on its
     * short side: some phones show static over the screen when a panel opens above that layer.
     */
    fun usesEngineLayer(smallestWidthDp: Int): Boolean = this == Auto && smallestWidthDp >= TABLET_WIDTH_DP

    companion object {
        const val TABLET_WIDTH_DP = 600
        val Default = Auto
        fun fromName(name: String?): LiveDrawing = entries.firstOrNull { it.name == name } ?: Default
    }
}
