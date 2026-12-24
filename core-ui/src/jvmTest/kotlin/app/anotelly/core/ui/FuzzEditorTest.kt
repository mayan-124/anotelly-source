package app.anotelly.core.ui

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.newId
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** Bug hunt round 1(b): random edits, then undo everything, redo everything, close and reopen. */
class FuzzEditorTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.open(store: NoteStore, id: String): EditorState {
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope, store.loadHistory(id, 500), 500)
            .also { it.viewport.setViewSize(800f, 1000f) }
    }

    private fun randomStroke(r: Random, w: Float, h: Float): Stroke {
        val b = StrokePoints.Builder()
        val x = r.nextFloat() * w; val y = r.nextFloat() * h
        for (i in 0..r.nextInt(2, 30)) b.add(x + i * 2f, y + (i % 5) * 3f, r.nextFloat(), timeMs = i * 4)
        return Stroke(newId(r), BrushSpec("pen", -16777216, 2f), b.build())
    }

    /** Page order, sizes, templates and stroke geometry (ids of strokes may change when moved). */
    private fun EditorState.snapshot(): String = pages.joinToString("|") { p ->
        "${p.id}:${p.width}x${p.height}:${p.template.id}:" +
            strokes(p.id).joinToString(",") { s -> "${s.points.size}@${s.points.x(0)},${s.points.y(0)}" }
    }

    @Test
    fun randomEditsUndoRedoAndReopen() = runTest {
        for (seed in 1..25) {
            val r = Random(seed)
            val store = JvmStore.open(null, clock)
            val id = store.createNotebook("T", pageCount = 3, template = Template.Lined)
            var e = open(store, id)
            val start = e.snapshot()
            var steps = 0
            repeat(40) {
                val ids = e.pages.map { it.id }
                val some = ids.filter { r.nextInt(3) == 0 }.ifEmpty { listOf(ids.random(r)) }
                val before = e.undoCount
                when (r.nextInt(10)) {
                    0, 1, 2 -> { val p = e.pages.random(r); e.addStroke(p.id, randomStroke(r, p.width, p.height)) }
                    3 -> e.insertBlankPage(r.nextInt(0, ids.size + 1))
                    4 -> e.deletePages(some)
                    5 -> e.movePagesTo(some, r.nextInt(ids.size))
                    6 -> e.movePagesToEdge(some, r.nextBoolean())
                    7 -> e.setPagesSize(some, PageSize(100f + r.nextInt(900), 100f + r.nextInt(900)), ResizeMode.entries.random(r))
                    8 -> e.duplicatePages(some)
                    9 -> e.setPagesTemplate(some, Template.builtIn.random(r))
                }
                if (e.undoCount > before) steps++
            }
            val end = e.snapshot()
            repeat(steps + 5) { e.undo() }
            assertEquals(start, e.snapshot(), "seed $seed: undo everything")
            repeat(steps + 5) { e.redo() }
            assertEquals(end, e.snapshot(), "seed $seed: redo everything")
            e.session.close()
            e = open(store, id)
            assertEquals(end, e.snapshot(), "seed $seed: reopen")
            repeat(steps + 5) { e.undo() }
            assertEquals(start, e.snapshot(), "seed $seed: undo after reopen")
            e.session.close()
        }
    }
}
