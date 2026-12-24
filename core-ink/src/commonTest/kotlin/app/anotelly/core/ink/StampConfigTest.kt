package app.anotelly.core.ink

import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.model.BrushIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StampConfigTest {
    private val chalk = PenConfig.default(BrushIds.STAMP_CHALK)

    @Test
    fun defaultsAreTheBuiltInPreset() {
        for (id in BrushIds.STAMP_ALL) {
            val c = PenConfig.default(id)
            val p = StampPresets.latest(id)
            assertEquals(p.size, c.width)
            assertEquals(p.copy(size = c.width), StampConfig.preset(c))
            assertEquals(listOf(StampVariant.builtIn(id)), c.stampVariants)
            assertEquals(p.label, c.label)
        }
    }

    @Test
    fun editingStoresOnlyChangesAndResetPutsItBack() {
        val edited = StampConfig.withParam(chalk, StampParam.Scatter, 0.6f)
        assertEquals(mapOf(StampParam.Scatter.key to 0.6f), StampConfig.active(edited).params)
        assertEquals(0.6f, StampConfig.preset(edited).scatter)
        // Setting it back to the built-in value removes the change.
        assertTrue(StampConfig.active(StampConfig.withParam(edited, StampParam.Scatter, StampPresets.chalk.scatter)).params.isEmpty())
        val reset = StampConfig.reset(edited.copy(width = 30f))
        assertEquals(chalk.stampVariants, reset.stampVariants)
        assertEquals(StampPresets.chalk.size, reset.width)
    }

    @Test
    fun duplicateRenameSelectDelete() {
        val edited = StampConfig.withParam(chalk, StampParam.Flow, 0.2f)
        val dup = StampConfig.duplicate(edited, "u1")
        assertEquals("u1", dup.stampActive)
        assertEquals("Chalk copy", StampConfig.active(dup).name)
        assertEquals(0.2f, StampConfig.preset(dup).flow)
        val renamed = StampConfig.rename(dup, "u1", "  Dusty  ")
        assertEquals("Dusty", StampConfig.active(renamed).name)
        assertEquals(renamed, StampConfig.rename(renamed, "u1", "   ")) // blank names are refused
        // Editing the duplicate leaves the built-in one alone.
        val d2 = StampConfig.withParam(renamed, StampParam.Flow, 0.9f)
        assertEquals(0.2f, StampConfig.preset(StampConfig.select(d2, StampVariant.BUILT_IN)).flow)
        // Reset of a duplicate keeps its name; delete falls back to the built-in one.
        assertEquals("Dusty", StampConfig.active(StampConfig.reset(d2)).name)
        val del = StampConfig.delete(d2, "u1")
        assertEquals(StampVariant.BUILT_IN, del.stampActive)
        assertEquals(1, del.stampVariants.size)
        assertEquals(del, StampConfig.delete(del, StampVariant.BUILT_IN))
    }

    @Test
    fun settingsEncodingRoundTripsWithAnyName() {
        var c = StampConfig.withParam(chalk, StampParam.Grain, 0.3f)
        c = StampConfig.duplicate(c, "abc123", "Na|me; with ~ odd, chars = ✓")
        c = StampConfig.withParam(c, StampParam.SizeTilt, 2f).copy(width = 17f, opacity = 0.6f)
        val back = PenConfig.decode(c.brushId, PenConfig.encode(c))
        assertEquals(c, back)
        // Settings written before stamp brushes existed still read.
        val old = PenConfig.encode(PenConfig.default(BrushIds.INK_PEN))
        assertEquals(PenConfig.default(BrushIds.INK_PEN), PenConfig.decode(BrushIds.INK_PEN, old))
        // A stamp config without variant fields gets its built-in variant.
        val bare = PenConfig.encode(c).split('|').take(11).joinToString("|")
        assertEquals(listOf(StampVariant.builtIn(c.brushId)), PenConfig.decode(c.brushId, bare)!!.stampVariants)
    }

    @Test
    fun malformedVariantsAreSkipped() {
        assertEquals(emptyList(), StampVariant.decode("x~zz~1~;~~~;a b~00~1~"))
        assertEquals(listOf(StampVariant("ok", "", 3, mapOf(3 to 0.5f))), StampVariant.decode("ok~~3~3=0.5,9=NaN,bad"))
    }

    @Test
    fun tooManyDuplicatesAreRefused() {
        var c = chalk
        repeat(40) { c = StampConfig.duplicate(c, "u$it") }
        assertEquals(StampVariant.MAX_VARIANTS, c.stampVariants.size)
    }
}
