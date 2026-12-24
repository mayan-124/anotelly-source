package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.storage.JvmStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SampleNotebookTest {
    @Test
    fun theSampleIsAnOrdinaryNotebookThatFitsItsPagesAndRebuildsFromItsLog() {
        val store = JvmStore.open(null) { 5L }
        val folder = store.createFolder("Start")
        val id = SampleNotebook.create(store, folder.id)
        val again = SampleNotebook.create(store)
        assertFalse(id == again, "asking twice makes two")
        val loaded = store.load(id)
        assertTrue(loaded.report.clean)
        val s = loaded.state
        assertEquals(folder.id, s.meta.folderId)
        assertEquals(1, store.dueCount(id, 5L), "one card is ready to review")
        for (page in s.pages) {
            val els = s.elements(page.id)
            assertTrue(els.isNotEmpty())
            for (e in els) assertTrue(e.x >= 0f && e.y >= 0f && e.x + e.w <= page.width && e.y + e.h <= page.height, "${e.id} is on the page")
            for (st in s.strokes(page.id)) st.bounds().let { assertTrue(it.left >= 0f && it.right <= page.width && it.bottom <= page.height, st.id) }
            // Text boxes do not run into the ones below them, measured with a wide stand-in for the font.
            val boxes = els.filter { it.type == ElementKind.Text }.map { e -> e to TextLines.height(e, TextLines.layout(e) { it.length * (e.fontSize ?: 14f) * 0.52f }) }
            for ((e, h) in boxes) for ((o, _) in boxes) if (o !== e && o.y > e.y && o.x < e.x + e.w && e.x < o.x + o.w) assertTrue(e.y + h <= o.y + 1f, "${e.id} (${h}) runs into ${o.id}")
        }
        assertEquals(listOf(true, false, false, false, false), Checklist.done(s.elements(s.pages[0].id).first { it.list == Checklist.LIST }.text!!).toList())
        val card = s.cards.single()
        assertTrue(card.isNew && card.isDue(5L))
    }
}
