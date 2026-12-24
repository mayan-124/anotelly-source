package app.anotelly.core.ui

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PaintOrder
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.shell.panelRig
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class HighlighterOrderTest {
    @AfterTest fun back() { PaintOrder.highlighterBehind = true }

    private fun s(id: String, brush: String) = Stroke(id, BrushSpec(brush, -1, 2f), StrokePoints.Builder().add(1f, 1f, 1f).add(9f, 9f, 1f).build())

    @Test
    fun drawingFollowsTheSettingAndEveryEditWhileTheFileKeepsItsOrder() = runTest {
        val r = panelRig()
        val e = r.editor
        fun drawn() = e.drawableStrokes(r.page).map { it.id }
        e.perform(listOf(Operation.AddStroke(r.page, s("a", "ink.pen")), Operation.AddStroke(r.page, s("h", BrushIds.HIGHLIGHTER))))
        assertEquals(listOf("h", "a"), drawn())
        assertSame(e.drawableStrokes(r.page), e.drawableStrokes(r.page), "sorted once, not once a frame")
        e.perform(listOf(Operation.AddStroke(r.page, s("b", "ink.pen"))))
        assertEquals(listOf("h", "a", "b"), drawn())
        e.undo(); assertEquals(listOf("h", "a"), drawn())
        assertEquals(listOf("a", "h"), e.strokes(r.page).map { it.id })
        r.app.settings.updateHighlighterBehind(false); advanceUntilIdle()
        assertEquals(listOf("a", "h"), drawn())
        // Remembered: a fresh start reads it before any page is drawn.
        PaintOrder.highlighterBehind = true
        r.app.settings.load()
        assertEquals(false, PaintOrder.highlighterBehind)
        coroutineContext.cancelChildren()
    }
}
