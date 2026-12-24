package app.anotelly.core.model

import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.StepLabels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageSizeTest {
    @Test
    fun presetsAreStoredPortraitAndRotateToLandscape() {
        for (p in PageSizes.presets) assertTrue(p.widthPt <= p.heightPt, p.id)
        assertEquals(PageSize(842f, 595f), PageSizes.preset("a4")!!.size(landscape = true))
        assertEquals(PageSize.A4, PageSizes.preset("a4")!!.size())
        assertEquals(PageSize.Letter, PageSizes.preset("letter")!!.size())
    }

    @Test
    fun sizeTextRoundTripsForPresetsLandscapeAndCustom() {
        for (p in PageSizes.presets) for (land in listOf(false, true)) {
            val size = p.size(land)
            assertEquals(size, PageSizes.decode(PageSizes.encode(size)), "${p.id} $land")
        }
        val custom = PageSize(300.5f, 400.25f)
        assertEquals("300.5x400.25", PageSizes.encode(custom))
        assertEquals(custom, PageSizes.decode("300.5x400.25"))
        // The values older versions saved still read.
        assertEquals(PageSize.A4, PageSizes.decode("a4"))
        assertEquals(PageSize.Letter, PageSizes.decode("letter"))
    }

    @Test
    fun badTextGivesTheFallbackAndOutOfRangeSizesAreClamped() {
        assertEquals(PageSize.A4, PageSizes.decode(null))
        assertEquals(PageSize.A4, PageSizes.decode(""))
        assertEquals(PageSize.Letter, PageSizes.decode("banana", PageSize.Letter))
        assertEquals(PageSize.Letter, PageSizes.decode("axb", PageSize.Letter))
        assertEquals(PageSizes.MIN_SIDE, PageSizes.decode("1x5000").width)
        assertEquals(PageSizes.MAX_SIDE, PageSizes.decode("1x9999").height)
        assertEquals(595f, PageSizes.clampSide(Float.POSITIVE_INFINITY))
        assertEquals(595f, PageSizes.clampSide(Float.NaN))
    }

    @Test
    fun customSizeFromTypedValuesInEveryUnit() {
        val mm = PageSizes.custom("210", "297", LengthUnit.Mm)!!
        assertEquals(595.3f, mm.width, 0.1f)
        assertEquals(841.9f, mm.height, 0.1f)
        assertEquals(PageSize(612f, 792f), PageSizes.custom("8,5", "11", LengthUnit.Inch))
        assertEquals(PageSize(300f, 400f), PageSizes.custom(" 300 ", "400", LengthUnit.Point))
        assertEquals(283.46f, PageSizes.custom("10", "10", LengthUnit.Cm)!!.width, 0.1f)
        assertNull(PageSizes.custom("", "10", LengthUnit.Mm))
        assertNull(PageSizes.custom("abc", "10", LengthUnit.Mm))
        assertNull(PageSizes.custom("-5", "10", LengthUnit.Mm))
        assertNull(PageSizes.custom("0", "10", LengthUnit.Mm))
        // Tiny and huge values stay inside the limits.
        assertEquals(PageSizes.MIN_SIDE, PageSizes.custom("1", "1", LengthUnit.Mm)!!.width)
        assertEquals(PageSizes.MAX_SIDE, PageSizes.custom("100", "100", LengthUnit.Inch)!!.width)
    }

    @Test
    fun describeNamesPresetsOrientationAndCustomSizes() {
        assertEquals("A4", PageSizes.describe(PageSize.A4))
        assertEquals("A4 landscape", PageSizes.describe(PageSize(842f, 595f)))
        assertEquals("Letter", PageSizes.describe(PageSize.Letter))
        assertEquals("Square", PageSizes.describe(PageSize(595f, 595f)))
        assertEquals("100 × 200 mm", PageSizes.describe(PageSizes.custom("100", "200", LengthUnit.Mm)!!))
        assertFalse(PageSizes.isLandscape(PageSize.A4))
        assertTrue(PageSizes.isLandscape(PageSizes.rotated(PageSize.A4)))
    }

    private fun state(): NotebookState {
        val s = NotebookState(TestData.meta())
        s.apply(Operation.AddPage(PageInfo("p1", Template.Lined, 595f, 842f), 0))
        s.apply(Operation.AddPage(PageInfo("p2", Template.Lined, 595f, 842f, pdfPageIndex = 0), 1))
        return s
    }

    @Test
    fun setPageSizeChangesOnlyThatPageAndUndoRestoresIt() {
        val s = state()
        val op = Operation.SetPageSize("p1", 842f, 595f)
        val inverse = Inverses.of(s, op)
        assertTrue(s.apply(op))
        assertEquals(842f, s.page("p1")!!.width)
        assertEquals(595f, s.page("p1")!!.height)
        assertEquals(595f, s.page("p2")!!.width)
        // Same size again changes nothing.
        assertFalse(s.apply(op))
        inverse.forEach { s.apply(it) }
        assertEquals(PageInfo("p1", Template.Lined, 595f, 842f), s.page("p1"))
    }

    @Test
    fun setPageSizeIgnoresBadValuesAndUnknownPages() {
        val s = state()
        assertFalse(s.apply(Operation.SetPageSize("nope", 100f, 100f)))
        assertFalse(s.apply(Operation.SetPageSize("p1", Float.NaN, 100f)))
        assertFalse(s.apply(Operation.SetPageSize("p1", 100f, 0f)))
        assertFalse(s.apply(Operation.SetPageSize("p1", Float.POSITIVE_INFINITY, 100f)))
        assertEquals(595f, s.page("p1")!!.width)
        assertEquals(emptyList(), Inverses.of(s, Operation.SetPageSize("nope", 100f, 100f)))
    }

    @Test
    fun setPageSizeSurvivesTheLogCodecAndHasAHistoryName() {
        val op = Operation.SetPageSize("p1", 420.5f, 595f)
        val back = OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(OpLogEntry("dev", 4L, 99L, op)))
        assertNotNull(back)
        assertEquals(op, back.op)
        assertEquals("Change page size", StepLabels.describe(state(), listOf(op)).label)
    }

    @Test
    fun anOlderReaderKeepsTheUnknownOpAndTheOldSize() {
        // A reader that does not know op type 14 sees Unknown, which replays as a no-op.
        val s = state()
        val unknown = Operation.Unknown(14, byteArrayOf(1, 2, 3))
        assertFalse(s.apply(unknown))
        assertEquals(595f, s.page("p1")!!.width)
    }
}
