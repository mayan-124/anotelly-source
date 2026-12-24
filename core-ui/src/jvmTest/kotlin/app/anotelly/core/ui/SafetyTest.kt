package app.anotelly.core.ui

import app.anotelly.core.storage.BackupTest
import app.anotelly.core.storage.LibraryCheck
import kotlin.test.*

class SafetyTest {
    private val day = 86_400_000L
    @Test fun theTopLineCountsWhatNeedsALook() {
        val good = SafetyWords.saving(null, 5L); val old = SafetyWords.backup(1L, 40 * day, true, false, 3); val none = SafetyWords.backup(null, day, false, false, 3)
        assertEquals("Your notes are safe", SafetyWords.all(listOf(good, SafetyWords.test(null, false, null))).title); assertEquals("One thing needs your attention", SafetyWords.all(listOf(good, old)).title); assertEquals("2 things need your attention", SafetyWords.all(listOf(none, old)).title); assertTrue("39 days" in old.title)
        assertEquals(Safe.Off, SafetyWords.backup(null, day, false, false, 0).state, "an empty library needs no backup")
    }
    @Test fun everyRowSaysWhatIsTrue() {
        assertEquals(Safe.Look, SafetyWords.saving("The disk is full.", 1L).state); assertEquals(Safe.Look, SafetyWords.backup(day, day, true, true, 1).state); assertTrue("yesterday" in SafetyWords.backup(day, 2 * day + 5, true, false, 1).title); assertTrue("last 24 hours" in SafetyWords.backup(2 * day, 2 * day, true, false, 1).title)
        val t = SafetyWords.test(BackupTest(12, listOf("Chemistry"), listOf("A", "B", "C", "D"), 5L shl 20), true, null); assertEquals(Safe.Good, t.state); assertTrue("12 notebooks" in t.title && "5 MB" in t.title && "\"Chemistry\"" in t.words && "and 1 more" in t.words, t.words); assertEquals(Safe.Look, SafetyWords.test(null, true, "gone").state)
        val hurt = LibraryCheck.Damaged("a", "Maths", 2, 0, false); assertEquals(Safe.Look, SafetyWords.health(LibraryCheck(3, 9, 4000, "ok", listOf(hurt))).state); assertEquals(Safe.Look, SafetyWords.health(LibraryCheck(3, 9, 4000, "row 4 missing", emptyList())).state)
        assertEquals(Safe.Good, SafetyWords.health(LibraryCheck(3, 9, 4000, "ok", listOf(LibraryCheck.Damaged("a", "Maths", 0, 3, false)))).state, "only old undo steps are lost"); assertTrue("1,234,567" in SafetyWords.health(LibraryCheck(1, 1, 1_234_567, "ok", emptyList())).words)
        assertEquals(Safe.Look, SafetyWords.space(100L shl 20)!!.state); assertEquals("1.5 GB left.", SafetyWords.space(1536L shl 20)!!.words); assertNull(SafetyWords.space(null))
    }
    @Test fun aFullDiskIsNamedEvenWhenTheDatabaseDoesNotSaySo() {
        val e = java.sql.SQLException("cannot rollback - no transaction is active"); assertTrue("full" in e.asSaveTrouble(true)); assertTrue("does not answer" in e.asSaveTrouble(false)); assertTrue("whole notebook" in IllegalStateException().asSaveTrouble(false))
    }
}
