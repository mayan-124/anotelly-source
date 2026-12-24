package app.anotelly.core.ink

import kotlin.test.*

/** Named palettes (docs/features/colour-picker.md). */
class PalettesTest {
    @Test fun readyOnesAreWholeAndTheFirstIsWhatTheAppHad() {
        assertEquals(BrushCatalog.colors, Palettes.ready[0].colors); assertEquals(Palettes.ready.size, Palettes.ready.map { it.id }.toSet().size)
        for (p in Palettes.ready) { assertTrue(p.colors.size in 8..12 && !p.own, p.name); assertEquals(p.colors.size, p.colors.toSet().size, p.name); assertTrue(p.colors.all { it ushr 24 == 255 }) }
        // Easy to tell apart: neighbours differ in brightness or clearly in hue, also without red against green.
        val l = Palettes.ready.single { it.id == "apart" }.colors.map { c -> val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255; val rg = .3 * r + .7 * g; rg to b.toDouble() }
        for (i in l.indices) for (j in 0 until i) assertTrue(kotlin.math.hypot(l[i].first - l[j].first, (l[i].second - l[j].second) * .6) > 14, "$i and $j look alike")
    }

    @Test fun ownOnesAreKeptAndDamagedOnesLeftOut() {
        val own = listOf(Palette("x1", "Biology", listOf(0xFF112233.toInt(), -1), own = true), Palette("x2", "Empty", emptyList(), own = true))
        assertEquals(own, Palettes.decode(Palettes.encode(own))); assertEquals(emptyList(), Palettes.decode(null)); assertEquals(emptyList(), Palettes.decode("basic|Mine|112233\n|a|112233\nno\nq|\u0001|11"))
        assertEquals(listOf(0xFF112233.toInt()), Palettes.decode("a|b|112233,zz,12345678,112233").single().colors); assertEquals(Palettes.MAX_COLORS, Palettes.cleanColors((0..99).toList()).size); assertEquals("ab", Palettes.cleanName(" a|b\n "))
    }

    @Test fun coloursAreFoundInText() {
        val p = Palettes.ready[1]; assertEquals(p.name to p.colors, Palettes.parse(p.toText()))
        assertEquals("" to listOf(0xFFAABBCC.toInt(), 0xFF010203.toInt()), Palettes.parse("#aabbcc;\ncolor: #010203; #AABBCC")); assertNull(Palettes.parse("no colours, only 12345 and #12")); assertNull(Palettes.parse(""))
    }
}
