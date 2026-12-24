package app.anotelly.core.ui

import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaserTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    @Test
    fun theTrailFadesAfterTheSetTime() {
        var t = 0L
        val l = LaserState { t }
        assertFalse(l.animating)
        l.begin(10f, 10f)
        assertTrue(l.animating)
        for (k in 1..10) { t += 16; l.move(10f + k * 5f, 10f) }
        l.end(70f, 10f)
        assertEquals(1, l.visibleTrails.size)
        val trail = l.visibleTrails[0]
        assertEquals(1f, l.alpha(trail.last(), trail))
        t += 1000
        assertTrue(l.tick())
        assertTrue(l.visibleTrails.isNotEmpty())
        // The oldest points fade first.
        val first = l.visibleTrails[0].first()
        val head = l.visibleTrails[0].last()
        assertTrue(l.alpha(first, l.visibleTrails[0]) < l.alpha(head, l.visibleTrails[0]))
        t += 600 // 1.6 s after the head was lifted: gone
        assertFalse(l.tick())
        assertTrue(l.visibleTrails.isEmpty())
        assertFalse(l.animating)
    }

    @Test
    fun aRestingPenKeepsItsDotLitAndDotModeKeepsOnePoint() {
        var t = 0L
        val l = LaserState { t }
        l.fadeMs = 500
        l.begin(0f, 0f)
        l.move(5f, 5f)
        t += 5000
        assertTrue(l.tick())
        val trail = l.visibleTrails.single()
        assertEquals(1, trail.size)
        assertEquals(1f, l.alpha(trail.last(), trail))
        l.end(5f, 5f)
        t += 499
        assertTrue(l.tick())
        t += 2
        assertFalse(l.tick())

        l.mode = LaserMode.Dot
        l.begin(0f, 0f)
        for (k in 1..20) l.move(k.toFloat(), 0f)
        assertEquals(1, l.visibleTrails.single().size)
        assertEquals(20f, l.visibleTrails.single().single().x)
        l.clear()
        assertTrue(l.visibleTrails.isEmpty())
    }

    @Test
    fun pointingWithTheLaserNeverWritesOrEntersUndo() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Blank)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        e.viewport.setViewSize(900f, 1000f)
        val page = e.pages[0].id
        val versionBefore = e.version
        e.tools.tool = Tool.Laser
        val g = e.gestures
        g.down(200f, 200f); for (k in 1..20) g.move(200f + k * 10f, 200f + k * 3f); g.up(400f, 260f)
        val trail = e.laser.visibleTrails.single()
        assertEquals(22, trail.size)
        assertTrue(e.strokes(page).isEmpty())
        assertTrue(e.elements(page).isEmpty())
        assertFalse(e.canUndo)
        assertEquals(versionBefore, e.version)
        // Stored in document coordinates: after a pan the trail moves with the page.
        val sy = e.viewport.toScreenY(trail.first().y)
        val oy = e.viewport.offsetY
        e.viewport.pan(0f, -50f)
        val moved = e.viewport.offsetY - oy
        assertTrue(moved < 0f, "the view scrolled")
        assertEquals(sy + moved, e.viewport.toScreenY(trail.first().y), 0.01f)
        // Saved and reopened: nothing of the laser is in the notebook.
        e.session.close()
        val saved = store.load(id).state
        assertTrue(saved.strokes(page).isEmpty())
        assertTrue(saved.elements(page).isEmpty())
    }

    @Test
    fun laserSettingsPersistAndReachTheEditor() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        assertEquals(DEFAULT_LASER_FADE_MS, first.settings.laserFadeMs)
        val l = LaserState()
        first.settings.updateLaser(l, color = LASER_COLORS[3], sizeDp = LASER_SIZES[2].first, fadeMs = 3000, mode = LaserMode.Dot)
        assertEquals(3000, l.fadeMs)
        assertEquals(LaserMode.Dot, l.mode)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        val l2 = LaserState()
        second.settings.applyLaser(l2)
        assertEquals(LASER_COLORS[3], l2.color)
        assertEquals(LASER_SIZES[2].first, l2.sizeDp)
        assertEquals(3000, l2.fadeMs)
        assertEquals(LaserMode.Dot, l2.mode)
    }

    @Test
    fun theTrailIsRoundedButKeepsItsEnds() {
        val xs = floatArrayOf(0f, 100f, 0f, 100f)
        val ys = floatArrayOf(0f, 0f, 100f, 100f)
        val (sx, sy, sa) = smoothTrail(xs, ys, floatArrayOf(1f, 1f, 1f, 0f))
        assertEquals(0f, sx.first()); assertEquals(0f, sy.first())
        assertEquals(100f, sx.last()); assertEquals(100f, sy.last())
        assertEquals(0f, sa.last())
        assertTrue(sx.size > xs.size)
        // The sharp corner at (100, 0) is cut.
        assertTrue(sx.zip(sy).none { (x, y) -> x == 100f && y == 0f })
    }
}
