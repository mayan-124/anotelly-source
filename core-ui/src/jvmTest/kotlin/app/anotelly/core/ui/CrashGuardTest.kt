package app.anotelly.core.ui

import app.anotelly.core.model.Template
import app.anotelly.core.storage.CrashStore
import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.*
import kotlin.test.*

class CrashGuardTest {
    private class Mem(var t: String? = null, val broken: Boolean = false) : CrashStore { override fun read() = t; override fun write(text: String) { if (broken) error("no disk"); t = text }; override fun clear() { t = null } }
    private var now = 1_000_000L
    private fun guard(m: Mem) = CrashGuard(m, "1.7.0", "Test") { now }
    private fun TestScope.settle() = repeat(12) { advanceUntilIdle(); Thread.sleep(2) }

    @Test fun theReportSaysWhereButNeverWhat() {
        val m = Mem(); val g = guard(m); g.step("undo"); g.step("Meine geheime Notiz <script>\n" + "x".repeat(200)); g.openBook = { "book-secret-id" }
        val inner = NumberFormatException("For input string: \"my diary entry\" in C:\\Users\\Someone\\notes.txt or /home/some one/a.txt, me@mail.example, https://a.example/x?token=1")
        g.caught(IllegalStateException("outer", app.anotelly.core.storage.NotebookNotFoundException("My private title").apply { initCause(inner) }))
        val r = CrashReport.decode(m.t)!!; assertEquals("book-secret-id", r.book)
        for (bad in listOf("diary", "Someone", "some one/a", "mail.example", "token", "private title", "book-secret-id", "<script>", "\n\n\n")) assertFalse(bad in r.text, "$bad in ${r.text}")
        for (good in listOf("Anotelly 1.7.0 on Test", "undo", "java.lang.IllegalStateException: outer", "NotebookNotFoundException", "Caused by: java.lang.NumberFormatException: For input string", "CrashGuardTest.kt")) assertTrue(good in r.text, "$good is missing in ${r.text}")
        assertTrue(r.text.length < 20_000)
    }

    @Test fun theGuardItselfNeverFails() {
        guard(Mem(broken = true)).caught(RuntimeException()); val g = guard(Mem("rubbish")); assertNull(g.last); g.openBook = { error("editor is broken") }; g.caught(StackOverflowError()); assertNull(CrashReport.decode("at=x\n\n")); assertNull(guard(Mem("")).last)
    }

    @Test fun theSameNotebookTwiceInARowIsCounted() {
        val m = Mem(); val g = guard(m); g.openBook = { "a" }; g.caught(RuntimeException()); now += 30_000; g.caught(RuntimeException()); assertEquals(2, CrashReport.decode(m.t)!!.times); now += CrashGuard.SOON_MS + 1; g.caught(RuntimeException()); assertEquals(1, CrashReport.decode(m.t)!!.times)
        g.openBook = { "b" }; g.caught(RuntimeException()); assertEquals(1, CrashReport.decode(m.t)!!.times)
    }

    @Test fun theNextStartOpensTheNotebookAndTellsOnce() = runTest {
        val store = JvmStore.open(null) { now }; val id = store.createNotebook("Biology", template = Template.Blank); val m = Mem()
        fun start(): AppState = AppState(store, StandardTestDispatcher(testScheduler), this, { now }).also { it.crash = guard(m) }
        guard(m).also { it.openBook = { id } }.caught(RuntimeException())
        val a = start(); a.recover(); settle(); assertEquals(id, a.editor?.notebookId); assertTrue("Your notes are saved" in a.message!!); a.note!!.run!!(); assertTrue(a.crash!!.showing)
        val b = start(); b.recover(); settle(); assertNull(b.editor, "told already"); assertNull(b.message); assertNotNull(b.crash!!.last, "but it can still be read"); b.crash!!.delete(); assertNull(m.t)
        // Twice in the same notebook: not a third time.
        guard(m).also { it.openBook = { id } }.caught(RuntimeException()); now += 5_000; guard(m).also { it.openBook = { id } }.caught(RuntimeException())
        val c = start(); c.recover(); settle(); assertNull(c.editor); assertTrue("library" in c.message!!)
        // The notebook is gone or in the trash: only the word about it.
        m.t = null; guard(m).also { it.openBook = { "gone" } }.caught(RuntimeException()); val d = start(); d.recover(); settle(); assertNull(d.editor); assertNotNull(d.message)
        coroutineContext.cancelChildren()
    }

    @Test fun unsavedChangesAreAskedAbout() = runTest {
        // Closing without trouble asks nothing (with trouble: SavingTroubleTest shows the session's side).
        val store = JvmStore.open(null) { now }; val a = AppState(store, StandardTestDispatcher(testScheduler), this, { now }); a.openNotebook(store.createNotebook("x")); settle(); assertTrue(a.mayClose { fail("asked") }); a.closeNotebook(); settle(); assertNull(a.editor); assertNull(a.message); coroutineContext.cancelChildren()
    }
}
