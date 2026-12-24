package app.anotelly.core.ui

import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The guard that stops a notebook opening in two copies of the app (Windows). */
class OpenGuardTest {
    private class Lease(val log: MutableList<String>, val id: String) : AutoCloseable {
        override fun close() { log += "release $id" }
    }

    @Test
    fun aRefusedNotebookDoesNotOpenAndSaysWhy() = runTest {
        val store = JvmStore.open(null) { 1L }
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })
        app.openGuard = { null }
        app.openNotebook(id)
        advanceUntilIdle()
        assertNull(app.editor)
        assertEquals(Screen.Library, app.screen)
        assertTrue(app.message!!.contains("another copy"), app.message)
        // And it can be tried again once the other copy lets go.
        val log = ArrayList<String>()
        app.openGuard = { Lease(log, it) }
        app.openNotebook(id)
        advanceUntilIdle()
        assertNotNull(app.editor)
        app.closeNotebook()
        advanceUntilIdle()
    }

    @Test
    fun theLeaseIsHeldWhileTheNotebookIsOpenAndReleasedAfterItIsClosed() = runTest {
        val store = JvmStore.open(null) { 1L }
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })
        val log = ArrayList<String>()
        app.openGuard = { Lease(log, it) }
        app.openNotebook(id)
        advanceUntilIdle()
        assertNotNull(app.editor)
        assertEquals(emptyList(), log, "held while open")
        app.closeNotebook()
        advanceUntilIdle()
        assertEquals(listOf("release $id"), log)
    }

    @Test
    fun aNotebookThatFailsToLoadGivesTheLeaseBack() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })
        val log = ArrayList<String>()
        app.openGuard = { Lease(log, it) }
        app.openNotebook("does-not-exist")
        advanceUntilIdle()
        assertNull(app.editor)
        assertEquals(listOf("release does-not-exist"), log)
    }
}
