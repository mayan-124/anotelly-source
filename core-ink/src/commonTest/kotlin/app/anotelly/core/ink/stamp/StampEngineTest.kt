package app.anotelly.core.ink.stamp

import app.anotelly.core.model.Affine
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StampEngineTest {
    private fun line(preset: StampPreset, pressure: Float, tilt: Float = 0f, msPerPt: Float = 2f, seed: Long = 1): DabBuffer {
        val e = DabEmitter(preset, seed)
        for (i in 0..100) e.add(i.toFloat(), 0f, pressure, tilt, 0f, (i * msPerPt).toLong())
        return e.dabs
    }

    private fun meanRadius(d: DabBuffer) = (0 until d.size).map { d.radius(it) }.average()
    private fun meanAlpha(d: DabBuffer) = (0 until d.size).map { d.alpha(it) }.average()

    private fun assertSameDabs(a: DabBuffer, b: DabBuffer, from: Int = 0) {
        assertEquals(a.size - from, b.size, "dab count")
        for (k in 0 until b.size * DabBuffer.STRIDE) assertEquals(a.data[from * DabBuffer.STRIDE + k], b.data[k], 1e-4f, "value $k")
    }

    @Test
    fun spacingFollowsDabSize() {
        val p = StampPresets.round.copy(sizeJitter = 0f, sizeDyn = Dynamics.None)
        val d = line(p, 1f)
        val expected = 100f / (p.spacing * p.size) + 1
        assertTrue(abs(d.size - expected) <= 2, "dabs ${d.size}, expected about $expected")
    }

    @Test
    fun spacingNeverCollapses() {
        val p = StampPresets.round.copy(size = 0.001f, spacing = 0.01f)
        val d = line(p, 1f)
        assertTrue(d.size <= 100f / DabEmitter.MIN_STEP + 2)
    }

    @Test
    fun pressureGrowsAndDarkensTheRoundBrush() {
        val light = line(StampPresets.round, 0.2f)
        val heavy = line(StampPresets.round, 0.9f)
        assertTrue(meanRadius(heavy) > meanRadius(light) * 2)
        assertTrue(meanAlpha(heavy) > meanAlpha(light) * 1.5)
    }

    @Test
    fun fastStrokesThinTheRoundBrush() {
        val slow = line(StampPresets.round, 0.7f, msPerPt = 10f)
        val fast = line(StampPresets.round, 0.7f, msPerPt = 0.5f)
        assertTrue(meanRadius(fast) < meanRadius(slow) * 0.9)
    }

    @Test
    fun tiltWidensAndFlattensThePencil() {
        val up = line(StampPresets.pencil, 0.6f, tilt = 0f)
        val laid = line(StampPresets.pencil, 0.6f, tilt = 1.2f)
        assertTrue(meanRadius(laid) > meanRadius(up) * 2)
        assertTrue((0 until laid.size).map { laid.roundness(it) }.average() < 0.7)
        assertTrue(meanAlpha(laid) < meanAlpha(up))
    }

    @Test
    fun everyPresetIsDeterministicPerSeed() {
        for (preset in StampPresets.all) {
            val a = line(preset, 0.5f, seed = 42)
            val b = DabEmitter.place(preset, 42, 101) { i, out ->
                out[0] = i.toFloat(); out[1] = 0f; out[2] = 0.5f; out[3] = 0f; out[4] = 0f; out[5] = i * 2f
            }
            assertSameDabs(a, b)
            if (preset.sizeJitter > 0f || preset.flowJitter > 0f) {
                val c = line(preset, 0.5f, seed = 43)
                assertTrue(a.data.copyOf(a.size * DabBuffer.STRIDE).contentEquals(c.data.copyOf(c.size * DabBuffer.STRIDE)).not(), "${preset.id}: other seed, other dabs")
            }
        }
    }

    @Test
    fun seedComesFromTheStrokeId() {
        assertEquals(StampSeed.fromId("abc"), StampSeed.fromId("abc"))
        assertNotEquals(StampSeed.fromId("abc"), StampSeed.fromId("abd"))
        // FNV-1a 64 of "a" (a fixed value: the same on every platform, forever).
        assertEquals(0xaf63dc4c8601ec8cUL.toLong(), StampSeed.fromId("a"))
    }

    @Test
    fun resumingFromAStateGivesTheSameDabs() {
        // A stroke cut at sample 40 (as a partial erase does) carries on with exactly the dabs the whole stroke had.
        val preset = StampPresets.chalk
        val whole = DabEmitter(preset, 9)
        val head = DabEmitter(preset, 9)
        for (i in 0..100) {
            whole.add(i.toFloat(), i * 0.3f, 0.3f + i / 200f, 0.2f, 0.4f, i * 3L)
            if (i <= 40) head.add(i.toFloat(), i * 0.3f, 0.3f + i / 200f, 0.2f, 0.4f, i * 3L)
        }
        val tail = DabEmitter(preset, 12345, start = head.state())
        for (i in 40..100) tail.add(i.toFloat(), i * 0.3f, 0.3f + i / 200f, 0.2f, 0.4f, i * 3L - 120)
        assertSameDabs(whole.dabs, tail.dabs, from = head.dabs.size)
    }

    @Test
    fun aCopyDoesNotDisturbTheOriginal() {
        val e = DabEmitter(StampPresets.chalk, 5)
        for (i in 0..20) e.add(i.toFloat(), 0f, 0.5f, 0f, 0f, i * 4L)
        val reference = DabEmitter(StampPresets.chalk, 5)
        for (i in 0..40) reference.add(i.toFloat(), 0f, 0.5f, 0f, 0f, i * 4L)
        // A predicted tail goes into a copy only.
        val c = e.copy()
        for (i in 21..30) c.add(i.toFloat(), 3f, 1f, 0f, 0f, i * 4L)
        for (i in 21..40) e.add(i.toFloat(), 0f, 0.5f, 0f, 0f, i * 4L)
        assertSameDabs(reference.dabs, e.dabs)
    }

    @Test
    fun scaledStrokeIsTheSameMarksLarger() {
        // Scaling a stroke by 2 (lasso) with unitScale 2 gives the same dab count, twice the size.
        val p = StampPresets.round.copy(sizeJitter = 0f)
        val a = DabEmitter(p, 3); val b = DabEmitter(p.copy(size = p.size * 2f), 3, unitScale = 2f)
        for (i in 0..60) {
            a.add(i.toFloat(), 0f, 0.6f, 0f, 0f, i * 3L)
            b.add(i * 2f, 0f, 0.6f, 0f, 0f, i * 3L)
        }
        assertEquals(a.dabs.size, b.dabs.size)
        for (i in 0 until a.dabs.size) {
            assertEquals(a.dabs.radius(i) * 2f, b.dabs.radius(i), 1e-3f)
            assertEquals(a.dabs.travel(i), b.dabs.travel(i), 1e-3f)
        }
    }

    @Test
    fun coverageBuildsUpButNeverPassesOne() {
        val style = StampStyle(StampPresets.round)
        val r = DabRaster(120, 40)
        val d = line(StampPresets.round, 1f)
        r.stamp(d, 0, d.size, style, 1f, 0f, -20f)
        val mid = r.coverage[20 * 120 + 50]
        assertTrue(mid > 0.9f && mid <= 1f, "coverage $mid")
        assertTrue(r.coverage.all { it in 0f..1f })
    }

    @Test
    fun grainIsFixedToThePage() {
        val g = PaperGrain()
        val lod = g.lod(1.5f, 4f)
        // The same page point reads the same grain whatever the view origin or zoom.
        val pageX = 37.3f; val pageY = 12.9f
        for (scale in listOf(0.5f, 1f, 3f)) for (ox in listOf(0f, 10f)) {
            val px = (pageX - ox) * scale
            assertEquals(lod.at(pageX, pageY), lod.at(px / scale + ox, pageY), 1e-4f)
        }
    }

    @Test
    fun grainOctavesFollowTheZoom() {
        val g = PaperGrain()
        // Far out the grain is flat (its average); close up all four octaves are in.
        assertTrue(g.lod(0.8f, 0.3f).isFlat)
        assertTrue(g.lod(0.8f, 0.3f).hiddenSigma > g.lod(0.8f, 40f).hiddenSigma)
        assertEquals(0f, g.lod(0.8f, 40f).hiddenSigma, 1e-4f)
    }

    /** Ink per page area and per-pixel detail of a pencil line at [scale] px per page unit. */
    private fun pencilAt(scale: Float, d: DabBuffer, style: StampStyle): Pair<Double, Double> {
        // A 10 x 4 pt window in the middle of the stroke.
        val w = (10f * scale).toInt(); val h = (4f * scale).toInt()
        val r = DabRaster(w, h)
        r.stamp(d, 0, d.size, style, scale, 45f, -2f)
        val ink = r.coverage.sum().toDouble() / (scale * scale)
        var grad = 0.0; var n = 0
        for (y in 0 until h) for (x in 1 until w) {
            val a = r.coverage[y * w + x]; val b = r.coverage[y * w + x - 1]
            if (a > 0.05f || b > 0.05f) { grad += abs(a - b); n++ }
        }
        return ink to grad / n.coerceAtLeast(1)
    }

    @Test
    fun pencilToneStaysTheSameFromFarOutTo800Percent() {
        val style = StampStyle(StampPresets.pencil)
        val e = DabEmitter(StampPresets.pencil, 77)
        for (i in 0..200) e.add(i * 0.5f, 0f, 0.55f, 0.3f, 0.5f, i * 4L)
        val base = pencilAt(2f, e.dabs, style).first
        for (s in listOf(0.7f, 1f, 4f, 8f, 16f)) {
            val ink = pencilAt(s, e.dabs, style).first
            assertTrue(abs(ink - base) / base < 0.2, "scale $s: ink $ink vs $base at 2 px/pt")
        }
    }

    @Test
    fun grainDetailGrowsWhenZoomingInInsteadOfBlurring() {
        val style = StampStyle(StampPresets.pencil)
        val e = DabEmitter(StampPresets.pencil, 77)
        for (i in 0..200) e.add(i * 0.5f, 0f, 0.55f, 0.3f, 0.5f, i * 4L)
        val at4 = pencilAt(4f, e.dabs, style).second
        val at16 = pencilAt(16f, e.dabs, style).second
        // One bilinear texture would show a quarter of the per-pixel detail at 4x the zoom.
        assertTrue(at16 > at4 * 0.45, "detail at 16 px/pt $at16 vs 4 px/pt $at4")
    }

    @Test
    fun zoomScalesTheMarkNotItsShape() {
        val style = StampStyle(StampPresets.round)
        val d = line(StampPresets.round, 0.8f)
        fun inked(scale: Float): Int {
            val r = DabRaster((110 * scale).toInt(), (30 * scale).toInt())
            r.stamp(d, 0, d.size, style, scale, -5f, -15f)
            return r.coverage.count { it > 0.5f }
        }
        val one = inked(1f); val three = inked(3f)
        // Area grows with the square of the zoom (within edge rounding).
        assertTrue(abs(three / 9f - one) / one < 0.15f, "1x $one, 3x $three")
    }

    @Test
    fun tipLevelsMatchTheDabSize() {
        val tips = TipPyramid(TipShape.Chalk, 0.9f)
        assertEquals(16, tips.forDiameter(4f).size)
        assertEquals(64, tips.forDiameter(50f).size)
        assertEquals(512, tips.forDiameter(400f).size)
        assertEquals(512, tips.forDiameter(4000f).size)
        // Every level is the same shape: the mean alpha agrees within a few percent.
        val means = TipPyramid.LEVELS.map { tips.forDiameter(it.toFloat()).alpha.average() }
        for (m in means) assertTrue(abs(m - means[3]) < 0.04, "level means $means")
    }

    @Test
    fun movedGrainMovesWithTheStroke() {
        // A stroke moved by (30, 10) with its frame mapping back draws exactly the same pixels, shifted.
        val p = StampPresets.chalk
        val d0 = line(p, 0.6f)
        val e = DabEmitter(p, 1)
        for (i in 0..100) e.add(i + 30f, 10f, 0.6f, 0f, 0f, (i * 2f).toLong())
        val r0 = DabRaster(240, 60); r0.stamp(d0, 0, d0.size, StampStyle(p), 2f, -5f, -15f)
        val r1 = DabRaster(240, 60); r1.stamp(e.dabs, 0, e.dabs.size, StampStyle(p, Affine.translate(-30f, -10f)), 2f, 25f, -5f)
        var diff = 0f
        for (i in r0.coverage.indices) diff = maxOf(diff, abs(r0.coverage[i] - r1.coverage[i]))
        assertTrue(diff < 0.02f, "max difference $diff")
    }

    @Test
    fun presetParamsRoundTrip() {
        val base = StampPresets.paint
        val edited = base.with(StampParam.Flow, 0.5f).with(StampParam.SizeTilt, 1.2f).with(StampParam.Tip, TipShape.Wash.code.toFloat())
        val diff = edited.diff(base)
        assertEquals(setOf(StampParam.Flow.key, StampParam.SizeTilt.key, StampParam.Tip.key), diff.keys)
        assertEquals(edited, base.withParams(diff))
        // Out-of-range and unknown values are clamped or skipped.
        assertEquals(1f, base.with(StampParam.Flow, 7f).flow)
        assertEquals(base, base.withParams(mapOf(999 to 3f)))
        assertEquals(base, base.with(StampParam.Flow, Float.NaN))
        // Every parameter key is unique and stays in range for every built-in preset.
        assertEquals(StampParam.entries.size, StampParam.entries.map { it.key }.toSet().size)
        for (pr in StampPresets.all) for (sp in StampParam.entries) assertTrue(pr[sp] in sp.min..sp.max, "${pr.id} ${sp.name} = ${pr[sp]}")
    }

    @Test
    fun presetVersionsFallBack() {
        val id = StampPresets.pencil.id
        assertEquals(StampPresets.latest(id), StampPresets.version(id, 99))
        assertEquals(1, StampPresets.version(id, 1).version)
        assertEquals(StampPresets.round, StampPresets.version("stamp.unknown", 1))
    }
}
