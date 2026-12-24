package app.anotelly.core.ink

import app.anotelly.core.model.*
import app.anotelly.core.model.format.StrokeCodec
import kotlin.test.*

class HighlighterTipsTest {
    private fun line(tip: HighlighterTip) = Stroke("sample", BrushSpec(BrushIds.HIGHLIGHTER, -1, 10f, highlighterTip = tip),
        StrokePoints.Builder().apply {
            add(10f, 10f, 0.5f, timeMs = 0)
            add(70f, 10f, 0.5f, timeMs = 50)
        }.build(), 500L)

    @Test fun legacyRoundAndEveryTipSurviveReload() {
        val legacy = PenConfig.encode(PenConfig.default(BrushIds.HIGHLIGHTER)).split('|').take(11).joinToString("|")
        assertEquals(HighlighterTip.Round, PenConfig.decode(BrushIds.HIGHLIGHTER, legacy)?.highlighterTip)
        assertEquals(8, PenConfig.highlighterColors.distinct().size)
        for (tip in HighlighterTip.entries) {
            val config = PenConfig.default(BrushIds.HIGHLIGHTER).copy(highlighterTip = tip)
            assertEquals(config, PenConfig.decode(BrushIds.HIGHLIGHTER, PenConfig.encode(config)))
            val bytes = StrokeCodec.encode(listOf(line(tip)))
            val restored = StrokeCodec.decode(bytes).strokes.single()
            assertEquals(tip, restored.brush.highlighterTip)
            assertEquals(500L, restored.startMs)
            assertContentEquals(bytes, StrokeCodec.encode(listOf(restored)))
            val p = StrokeOutline.polygon(restored)
            when (tip) {
                HighlighterTip.Round -> assertTrue(p.size > 8)
                HighlighterTip.Square -> { assertEquals(8, p.size); assertEquals(5f, p[0]); assertEquals(p[0], p[6]) }
                HighlighterTip.Chisel -> { assertEquals(8, p.size); assertNotEquals(p[0], p[6]) }
            }
        }
    }
}
