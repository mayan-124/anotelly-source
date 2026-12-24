package app.anotelly.core.ui

import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.WidthRange
import app.anotelly.core.model.PageSizes
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Bug hunt round 1(b): saved-setting strings from older or damaged files must never crash a decoder. */
class FuzzSettingsTest {
    private val tokens = listOf("|", ";", ",", ":", "x", "-l", "NaN", "Infinity", "-Infinity", "1e40", "-1e40", "0", "-1", "3", "0.5",
        "true", "false", "v1", "1", "ffffffff", "zz", "", " ", "FitWidthOrLevel", "Stroke", "99999999999", "1.0E-5", "a4", "-")

    private fun junk(r: Random): String = buildString { repeat(r.nextInt(0, 14)) { append(tokens.random(r)) } }

    @Test
    fun decodersNeverThrowAndStayInRange() {
        val r = Random(3)
        repeat(20000) {
            val t = junk(r)
            ZoomSettings.decode(t).also { assertTrue(it.level in ZoomSettings.MIN_LEVEL..ZoomSettings.MAX_LEVEL, "zoom level for '$t'") }
            ViewMemory.decode(t)
            EraserConfig.decode(t).also { assertTrue(it.radiusDp.isFinite(), "eraser radius for '$t'") }
            BucketConfig.decode(t)
            FocusConfig.decode(t)
            FocusSession.decode(t)
            HandwritingConfig.decode(t)
            PdfMarkupConfig.decode(t)
            ShapeConfig.decode(t)
            TextStyleConfig.decode(t)
            FavoritePen.decode(t)
            WidthRange.decode(t)
            PageSizes.decode(t).also { assertTrue(it.width.isFinite() && it.width > 0f && it.height.isFinite() && it.height > 0f, "page size for '$t'") }
            for (id in listOf("pen", "ink.pen", "stamp.pencil", "highlighter")) PenConfig.decode(id, "1|" + t)
            PenConfig.decode("ink.pen", "1|ff000000|2|1|0|0|1|1|0|1|ff000000|$t")
        }
    }
}
