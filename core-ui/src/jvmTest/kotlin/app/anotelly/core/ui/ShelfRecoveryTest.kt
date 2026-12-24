package app.anotelly.core.ui

import app.anotelly.core.storage.*
import app.anotelly.core.model.*
import kotlin.test.*

class ShelfRecoveryTest {
    @Test fun dueClockReplacementAndRestart() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val file = dir.resolve("dummy.db").absolutePath
            val db = JvmStore.open(file) { 1L }
            assertNull(recentBook(emptyList()))
            val id = db.createNotebook("x".repeat(512))
            val state = db.load(id).state
            val side = CardSide(state.pages.first().id, 1f, 1f, 20f, 20f)
            assertEquals(0, db.dueCount(id, 1))
            state.restoreCards(listOf(Flashcard("card", side, side, 1, due = 5)))
            db.importNotebook(state, emptyList())
            assertEquals(0, db.dueCount(id, 4))
            assertEquals(1, db.dueCount(id, 5))
            db.putSetting("shelf.sort", ShelfSort.Title.name)
            val reopened = JvmStore.open(file) { 1L }
            assertEquals(1, reopened.dueCount(id, 6))
            assertEquals("Title", reopened.getSetting("shelf.sort"))
            val book = reopened.summary(id)!!.copy(openedAt = 2)
            assertEquals(512, recentBook(listOf(book))!!.title.length)
            assertEquals("changed", recentBook(listOf(book.copy(title = "changed")))!!.title)
            reopened.deleteNotebook(id)
            assertNull(recentBook(reopened.notebooks()))
            assertFails { reopened.dueCount(id, 6) }
        } finally { dir.deleteRecursively() }
    }
}
