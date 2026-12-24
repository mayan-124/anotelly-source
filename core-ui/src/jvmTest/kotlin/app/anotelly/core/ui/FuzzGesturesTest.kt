package app.anotelly.core.ui

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.newId
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Bug hunt round 3: random pen / lasso / shape / text-box gestures mixed with undo, redo, page edits,
 * zoom and clipboard. Nothing may throw, and undoing everything must give back the first state.
 */
class FuzzGesturesTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun ToolState.eraserConfigForTest(r: Random) {
        eraserMode = if (r.nextBoolean()) EraserMode.Stroke else EraserMode.Partial
        eraserFilter = app.anotelly.core.ink.EraserFilter.entries.random(r)
    }

    private fun stroke(r: Random, w: Float, h: Float): Stroke {
        val b = StrokePoints.Builder()
        val x = r.nextFloat() * w * 0.8f; val y = r.nextFloat() * h * 0.8f
        for (i in 0..r.nextInt(2, 25)) b.add(x + i * 3f, y + (i % 4) * 5f, 0.5f, timeMs = i * 4)
        return Stroke(newId(r), BrushSpec("pen", -16777216, 2f), b.build())
    }

    @Test
    fun randomGesturesNeverThrowAndUndoBack() = runTest {
        val tools = listOf(Tool.Lasso, Tool.Lasso, Tool.Lasso, Tool.Shape, Tool.Text, Tool.Tape, Tool.Sticker, Tool.Card, Tool.Eyedropper, Tool.Laser)
        // The fast set (-Pfast) runs a sixth of the seeds.
        val seeds = if (System.getProperty("anotelly.fast") != null) 20 else 120
        for (seed in 1..seeds) {
            val r = Random(seed)
            val store = JvmStore.open(null, clock)
            val id = store.createNotebook("T", pageCount = 3, template = Template.Lined)
            val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
            val e = EditorState(session, backgroundScope)
            e.viewport.setViewSize(800f, 600f)
            e.gestures.density = 1f
            val empty = e.pages.joinToString("|") { p -> p.id + ":" + p.width + "x" + p.height + ":0:0" }
            for (p in e.pages.toList()) repeat(4) { e.addStroke(p.id, stroke(r, p.width, p.height)) }
            fun sig() = e.pages.joinToString("|") { p -> p.id + ":" + p.width + "x" + p.height + ":" + e.strokes(p.id).sumOf { it.points.size } + ":" + e.elements(p.id).size }
            val start = sig()
            val baseline = e.undoCount
            repeat(200) { n ->
                val tool = tools.random(r)
                val beforeSig = sig(); val beforeUndo = e.undoCount; val beforeRedo = e.redoCount
                val kind = r.nextInt(17)
                var what = "$kind"
                when (kind) {
                    in 0..6 -> {
                        e.tools.tool = tool
                        what = "gesture with $tool"
                        val x0 = r.nextFloat() * 800f; val y0 = r.nextFloat() * 600f
                        e.gestures.down(x0, y0)
                        repeat(r.nextInt(0, 12)) { e.gestures.move(r.nextFloat() * 900f - 50f, r.nextFloat() * 700f - 50f) }
                        e.gestures.up(r.nextFloat() * 800f, r.nextFloat() * 600f)
                    }
                    7 -> e.undo()
                    8 -> e.redo()
                    9 -> when (r.nextInt(7).also { what = "selection op $it" }) {
                        0 -> e.selectAll(e.pages.random(r).id)
                        1 -> e.deleteSelection()
                        2 -> e.flipSelection(r.nextBoolean())
                        3 -> e.rotateSelection90(r.nextBoolean())
                        4 -> e.duplicateSelection()
                        5 -> { e.copySelection(); e.paste(e.pages.random(r).id, r.nextFloat() * 500f, r.nextFloat() * 700f) }
                        6 -> e.recolorSelection(r.nextInt())
                    }
                    10 -> e.viewport.zoomTo(0.2f + r.nextFloat() * 6f, animated = false)
                    11 -> e.viewport.pan(r.nextFloat() * 400f - 200f, r.nextFloat() * 800f - 400f)
                    12 -> e.sendSelectionToPage(e.pages.random(r).id, r.nextBoolean())
                    13 -> e.gestures.cancel()
                    14 -> {
                        val p = e.pages.random(r)
                        e.tools.eraserConfigForTest(r)
                        e.beginErase()
                        repeat(r.nextInt(1, 5)) { e.eraseAlong(p.id, r.nextFloat() * p.width, r.nextFloat() * p.height, r.nextFloat() * p.width, r.nextFloat() * p.height, 3f + r.nextFloat() * 30f) }
                        e.endErase()
                        what = "erase"
                    }
                    15 -> { what = "page op"; val ids = e.pages.map { it.id }; when (r.nextInt(3)) { 0 -> e.insertBlankPage(r.nextInt(0, ids.size + 1)); 1 -> e.deletePages(listOf(ids.random(r))); 2 -> e.setPagesSize(listOf(ids.random(r)), PageSize(200f + r.nextInt(600), 200f + r.nextInt(600)), ResizeMode.entries.random(r)) } }
                    16 -> { what = "move pages"; val ids = e.pages.map { it.id }; e.movePagesTo(listOf(ids.random(r)), r.nextInt(ids.size)) }
                }
                // An edit must be an undo step: the state may only change together with the step count (undo / redo move both).
                if (kind != 7 && kind != 8 && kind != 13 && sig() != beforeSig && e.undoCount == beforeUndo && e.redoCount == beforeRedo) {
                    throw AssertionError("seed $seed action $n ($what) changed the notebook without an undo step: $beforeSig -> ${sig()}")
                }
                // Every new step must undo to exactly where it started and redo to exactly where it ended.
                if (kind != 7 && kind != 8 && e.undoCount == beforeUndo + 1 && e.redoCount == 0) {
                    val after = sig()
                    e.undo()
                    if (sig() != beforeSig) throw AssertionError("seed $seed action $n ($what): undo did not restore\n before: $beforeSig\n after undo: ${sig()}")
                    e.redo()
                    if (sig() != after) throw AssertionError("seed $seed action $n ($what): redo did not restore\n expected: $after\n got: ${sig()}")
                }
            }
            e.gestures.cancel()
            e.tools.tool = Tool.Pen
            // Everything done after the start is undoable: go all the way back.
            repeat(e.undoCount) { e.undo() }
            assertEquals(empty, sig(), "seed $seed: undo everything")
            session.close()
        }
    }
}
