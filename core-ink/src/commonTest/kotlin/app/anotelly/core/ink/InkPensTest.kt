package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InkPensTest {
    /**
     * A straight stroke heading [angleDeg] at [speed] page units per second (samples every 8 ms),
     * [pressure] per sample (0..1 along the stroke), [length] page units long.
     */
    private fun line(
        id: String,
        speed: Float,
        length: Float = 120f,
        angleDeg: Float = 0f,
        pressure: (Float) -> Float = { 0.6f },
        width: Float = 2.4f,
        params: Map<Int, Float> = emptyMap(),
        endSpeed: Float? = null,
    ): Stroke {
        val a = angleDeg * kotlin.math.PI.toFloat() / 180f
        val b = StrokePoints.Builder()
        var d = 0f; var t = 0
        while (d <= length) {
            val u = d / length
            b.add(20f + cos(a) * d, 20f + sin(a) * d, pressure(u), timeMs = t)
            val v = if (endSpeed != null && u > 0.8f) endSpeed else speed
            d += v * 0.008f
            t += 8
        }
        return Stroke("s", BrushSpec(id, 0xFF1E4FD8.toInt(), width, ink = InkSpec(1, params)), b.build())
    }

    private fun mid(a: FloatArray, from: Float = 0.3f, to: Float = 0.7f): FloatArray =
        a.copyOfRange((a.size * from).toInt(), (a.size * to).toInt())

    private fun FloatArray.spread() = (maxOrNull()!! - minOrNull()!!) / (average().toFloat())

    @Test
    fun ballpointKeepsANearlyConstantWidthAndDarkensWithPressure() {
        val ramp = line(BrushIds.INK_BALLPOINT, 200f, pressure = { it })
        val w = mid(InkPens.widths(ramp), 0.2f, 0.95f)
        // Pressure 0.2 → 0.95 changes the width by well under 20 %.
        assertTrue(w.spread() < 0.2f, "ballpoint width spread ${w.spread()}")
        val s = InkPens.shape(ramp)
        val n = s.core.size
        assertTrue(s.core[(n * 0.9f).toInt()] > s.core[(n * 0.2f).toInt()] + 0.2f, "harder is darker")
        assertNotNull(InkPens.marks(ramp)).also { assertTrue(it.baseAlpha < 1f) }
    }

    @Test
    fun ballpointLeavesABlobWhereItStarts() {
        val s = line(BrushIds.INK_BALLPOINT, 200f)
        val w = InkPens.widths(s)
        val body = mid(w).average().toFloat()
        assertTrue(w[0] > body * 1.25f, "start ${w[0]} vs body $body")
        assertEquals(1f, InkPens.shape(s).core[0], 1e-3f)
        // Without the blob the start is like the body.
        val plain = InkPens.widths(line(BrushIds.INK_BALLPOINT, 200f, params = mapOf(InkParam.START_BLOB to 0f)))
        assertTrue(plain[0] < body * 1.05f)
    }

    @Test
    fun ballpointSkipsOnlyWhenVeryFast() {
        fun skipped(speed: Float) = InkPens.shape(line(BrushIds.INK_BALLPOINT, speed, length = 600f)).core.count { it < 0.1f }
        assertEquals(0, skipped(150f))
        assertTrue(skipped(1200f) > 0, "fast ballpoint should skip")
        assertEquals(0, InkPens.shape(line(BrushIds.INK_BALLPOINT, 1200f, length = 600f, params = mapOf(InkParam.SKIP to 0f))).core.count { it < 0.1f })
    }

    @Test
    fun fountainSwellsWithPressureAndSlownessAndThinsWhenFast() {
        val slow = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 20f, length = 40f))).average()
        val fast = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 800f))).average()
        assertTrue(slow > fast * 1.5, "slow $slow fast $fast")
        val light = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, pressure = { 0.1f }))).average()
        val hard = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, pressure = { 1f }))).average()
        assertTrue(hard > light * 1.8, "hard $hard light $light")
    }

    @Test
    fun fountainNibWidthDependsOnDirection() {
        // Nib at 45°: a stroke at 135° runs across the broad side, one at 45° along the edge.
        val across = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, angleDeg = 135f))).average()
        val along = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, angleDeg = 45f))).average()
        assertTrue(across > along * 1.35, "across $across along $along")
        // A round nib (100 %) does not care.
        val round = mapOf(InkParam.NIB_THIN to 1f)
        val a = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, angleDeg = 135f, params = round))).average()
        val b = mid(InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, angleDeg = 45f, params = round))).average()
        assertEquals(a, b, a * 0.02)
    }

    @Test
    fun fountainPoolsAtASlowEndAndTapersAtAFlickedEnd() {
        val resting = line(BrushIds.INK_FOUNTAIN, 200f, endSpeed = 15f)
        val rw = InkPens.widths(resting)
        val body = mid(rw).average().toFloat()
        assertTrue(rw.last() > body * 1.1f, "pool ${rw.last()} vs body $body")
        assertTrue(InkPens.shape(resting).core.last() > 0.95f, "pool is dark")
        val flicked = InkPens.widths(line(BrushIds.INK_FOUNTAIN, 200f, endSpeed = 900f))
        assertTrue(flicked.last() < mid(flicked).average() * 0.6, "taper ${flicked.last()}")
    }

    @Test
    fun aLiveStrokeHasNoEffectAtItsUnfinishedEnd() {
        val flicked = line(BrushIds.INK_FOUNTAIN, 200f, endSpeed = 900f)
        val done = InkPens.widths(flicked)
        val live = InkPens.widths(flicked, live = true)
        assertTrue(live.last() > done.last() * 1.5f)
        // The start is the same either way.
        assertEquals(done[0], live[0], 1e-5f)
    }

    @Test
    fun penIsEvenCrispAndSolid() {
        val s = line(BrushIds.INK_PEN, 300f, pressure = { 0.3f + 0.6f * it })
        val w = InkPens.widths(s)
        assertTrue(w.toTypedArray().toFloatArray().spread() < 0.15f, "pen spread ${w.spread()}")
        assertNull(InkPens.marks(s), "the pen is drawn solid, no runs")
        // Same width at a slow and a fast stroke, and no pooling.
        val slow = mid(InkPens.widths(line(BrushIds.INK_PEN, 20f, length = 40f))).average()
        val fast = mid(InkPens.widths(line(BrushIds.INK_PEN, 800f))).average()
        assertEquals(slow, fast, slow * 0.01)
    }

    @Test
    fun theThreePensDifferMeasurably() {
        // The same stroke: varying pressure and speed.
        fun spread(id: String): Float {
            val b = StrokePoints.Builder()
            var t = 0
            for (i in 0..150) {
                val u = i / 150f
                b.add(20f + i * (1.5f + 2f * sin(u * 6f)), 30f + 10f * sin(u * 9f), 0.2f + 0.7f * sin(u * 3.14f), timeMs = t)
                t += 8
            }
            return InkPens.widths(Stroke("x", BrushSpec(id, -16777216, 2.4f, ink = InkSpec()), b.build())).spread()
        }
        val ball = spread(BrushIds.INK_BALLPOINT); val pen = spread(BrushIds.INK_PEN); val fountain = spread(BrushIds.INK_FOUNTAIN)
        assertTrue(fountain > ball * 2f && fountain > pen * 2f, "fountain $fountain ball $ball pen $pen")
    }

    @Test
    fun theLookIsDeterministicAndSurvivesMovingAndRecolouring() {
        val s = line(BrushIds.INK_FOUNTAIN, 300f, pressure = { 0.3f + 0.5f * it })
        val a = InkPens.shape(s)
        val again = InkPens.shape(s.copy(id = "other"))
        assertTrue(a.widths.contentEquals(again.widths) && a.core.contentEquals(again.core))
        val moved = s.copy(id = "m", brush = s.brush.copy(colorArgb = 0xFFD32F2F.toInt()), points = s.points.translated(37f, -12f))
        val m = InkPens.shape(moved)
        for (i in a.widths.indices) {
            assertEquals(a.widths[i], m.widths[i], 1e-3f)
            assertEquals(a.core[i], m.core[i], 1e-3f)
        }
    }

    @Test
    fun strokesKeepTheirPresetVersionAndValues() {
        val changed = line(BrushIds.INK_FOUNTAIN, 200f, params = mapOf(InkParam.NIB_THIN to 1f, InkParam.POOLING to 0f, 999 to 5f))
        val pr = InkPresets.resolve(changed)
        assertEquals(1f, pr.nibThin)
        assertEquals(0f, pr.pooling)
        assertEquals(InkPresets.fountainV1.speedThin, pr.speedThin)
        // Out-of-range values are clamped, unknown versions fall back to the newest known.
        assertEquals(InkParam.ranges.getValue(InkParam.SKIP).endInclusive, InkPresets.fountainV1.with(mapOf(InkParam.SKIP to 7f)).skip)
        assertEquals(InkPresets.latest(BrushIds.INK_PEN), InkPresets.get(BrushIds.INK_PEN, 99))
        // Unknown ink ids (newer apps) draw as the pen.
        assertEquals(BrushIds.INK_PEN, InkPresets.latest("ink.future").id)
        assertEquals(BrushIds.INK_PEN, BrushCatalog.get("ink.future").id)
    }

    @Test
    fun oldPensKeepTheirOldLook() {
        // A stroke with the old id is drawn by the old width formula, unchanged.
        val b = StrokePoints.Builder()
        for (i in 0..50) b.add(10f + i, 10f, i / 50f, timeMs = i * 8)
        for (old in listOf(BrushIds.PEN, BrushIds.BALLPOINT, BrushIds.FOUNTAIN)) {
            val s = Stroke("o", BrushSpec(old, -16777216, 2.4f), b.build())
            val w = StrokeWidths.widths(s)
            val def = BrushCatalog.get(old)
            for (i in 0..50) assertEquals(def.widthAt(2.4f, s.points.pressure(i)), w[i], 1e-5f)
            assertNull(BrushMarks.marks(s))
        }
    }

    @Test
    fun outlinesAndRunsStayFiniteForDegenerateStrokes() {
        val dot = StrokePoints.Builder().add(5f, 5f, 0.5f).build()
        val same = StrokePoints.Builder().apply { repeat(5) { add(5f, 5f, 0.5f, timeMs = 0) } }.build()
        val noTime = StrokePoints.Builder().apply { for (i in 0..20) add(5f + i, 5f, 0.5f) }.build()
        for (id in BrushIds.INK_ALL) for (p in listOf(dot, same, noTime)) {
            val s = Stroke("d", BrushSpec(id, -16777216, 2f, ink = InkSpec()), p)
            val poly = StrokeOutline.polygon(s)
            assertTrue(poly.isNotEmpty() && poly.all { it.isFinite() }, "$id ${p.size}")
            BrushMarks.marks(s)?.runs?.forEach { r -> assertTrue(r.points.all { it.isFinite() } && r.width.isFinite() && r.alpha in 0f..1f) }
        }
    }

    @Test
    fun penSettingsCarryInkValuesAndMigrateOldPens() {
        val c = PenConfig.default(BrushIds.INK_FOUNTAIN).copy(inkParams = mapOf(InkParam.NIB_ANGLE to 30f, InkParam.POOLING to InkPresets.fountainV1.pooling)).clamped()
        // Only values that differ from the preset are kept.
        assertEquals(mapOf(InkParam.NIB_ANGLE to 30f), c.inkParams)
        assertEquals(c, PenConfig.decode(BrushIds.INK_FOUNTAIN, PenConfig.encode(c)))
        assertEquals(30f, c.inkPreset.nibAngle)
        // Old saved settings move to the ink pen with the same colour and a matching mid width.
        val old = PenConfig.default(BrushIds.PEN).copy(color = 0xFF2E7D32.toInt(), width = 2.4f)
        val m = PenConfig.migrate(BrushIds.PEN, PenConfig.encode(old))!!
        assertEquals(BrushIds.INK_PEN, m.brushId)
        assertEquals(old.color, m.color)
        val oldMid = BrushCatalog.pen.widthAt(2.4f, 0.5f)
        val newMid = BrushCatalog.inkPen.widthAt(m.width, 0.5f)
        assertEquals(oldMid, newMid, 0.1f)
        assertNull(PenConfig.migrate(BrushIds.PENCIL, PenConfig.encode(PenConfig.default(BrushIds.PENCIL))))
        // The toolbar offers the ink pens; the old ids open them.
        assertTrue(PenPresets.pens.map { it.brushId }.containsAll(BrushIds.INK_ALL))
        assertTrue(PenPresets.pens.none { it.brushId in listOf(BrushIds.PEN, BrushIds.BALLPOINT, BrushIds.FOUNTAIN) })
        assertEquals(BrushIds.INK_FOUNTAIN, PenPresets.forBrush(BrushIds.FOUNTAIN).brushId)
    }
}
