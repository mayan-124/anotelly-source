package app.anotelly.core.ui

import app.anotelly.core.storage.RESTORABLE_SETTINGS
import app.anotelly.core.storage.RestoreChoice
import app.anotelly.core.storage.RestoreItem
import app.anotelly.core.storage.RestoreOutcome
import app.anotelly.core.storage.RestoreState
import kotlin.test.*

class RestoreTextTest {
    private val new = RestoreItem("new-id-1", "Gone", RestoreState.New)
    private val newBinned = RestoreItem("new-id-2", "Old", RestoreState.New, trashedInBackup = true)
    private val kept = RestoreItem("kept-id", "Backup title", RestoreState.InLibrary, localTitle = "Kept")
    private val binned = RestoreItem("binned-id", "Binned", RestoreState.InTrash, localTitle = "Binned")
    private val items = listOf(new, newBinned, kept, binned)

    @Test fun theDefaultChoiceIsAlwaysToKeep() {
        assertTrue(RestoreText.choices(new).isEmpty())
        assertEquals(listOf("Keep mine", "Replace with backup"), RestoreText.choices(kept).map { it.second })
        assertEquals(listOf("Skip", "Restore from Trash", "Replace Trash copy"), RestoreText.choices(binned).map { it.second })
        for (item in listOf(kept, binned)) assertEquals(RestoreChoice.Skip, RestoreText.choices(item).first().first)
    }

    @Test fun countsOnlyWhatWillChange() {
        assertEquals("4 notebooks in this backup · 2 new · 1 already here · 1 in Trash", RestoreText.summary(items))
        assertEquals("1 notebook in this backup · 1 in Trash", RestoreText.summary(listOf(binned)))
        assertEquals(0, RestoreText.changes(listOf(kept, binned), emptyMap()))
        assertEquals(2, RestoreText.changes(items, mapOf(kept.id to RestoreChoice.Skip)))
        assertEquals(3, RestoreText.changes(items, mapOf(binned.id to RestoreChoice.MoveFromTrash)))
    }

    @Test fun namesUseThisDevicesTitleAndSeparateDuplicates() {
        assertEquals("Kept", RestoreText.name(kept, items))
        val twin = binned.copy(id = "other-twin-id")
        assertEquals("Binned · inned-id", RestoreText.name(binned, listOf(binned, twin)))
    }

    @Test fun saysWhichCopyWasEditedLater() {
        val item = kept.copy(backupEditedAt = 5, localEditedAt = 3)
        assertEquals("Backup is newer", RestoreText.newer(item))
        assertEquals("Library is newer", RestoreText.newer(item.copy(localEditedAt = 9)))
        assertEquals("Same", RestoreText.newer(item.copy(localEditedAt = 5)))
        assertNull(RestoreText.newer(new))
        assertEquals("Library copy edited d3\nBackup copy edited d5", RestoreText.edited(item) { "d$it" })
        assertEquals("Backup copy edited d0", RestoreText.edited(new) { "d$it" })
        assertTrue(RestoreText.edited(binned.copy(localEditedAt = 1)) { "d" }.startsWith("Library copy (in Trash)"))
    }

    @Test fun applyToAllFitsEachNotebookAndSparesTheOnesSetByHand() {
        val kept2 = kept.copy(id = "kept-2")
        val binned2 = binned.copy(id = "binned-2")
        val all = listOf(new, kept, kept2, binned, binned2)
        assertEquals(listOf("Restore from Trash", "Replace", "Skip"), RestoreText.bulkChoices(all).map { it.second })
        assertEquals(listOf("Replace", "Skip"), RestoreText.bulkChoices(listOf(kept, kept2)).map { it.second })
        assertTrue(RestoreText.bulkChoices(listOf(new, kept)).isEmpty())

        val byHand = setOf(kept.id, binned.id)
        val mine = mapOf(binned.id to RestoreChoice.Replace)
        val trash = RestoreText.applyToAll(all, mine, byHand, RestoreChoice.MoveFromTrash)
        assertEquals(mine + (binned2.id to RestoreChoice.MoveFromTrash), trash)
        val replaced = RestoreText.applyToAll(all, trash, byHand, RestoreChoice.Replace)
        assertEquals(mapOf(binned.id to RestoreChoice.Replace, kept2.id to RestoreChoice.Replace,
            binned2.id to RestoreChoice.Replace), replaced)
        val skipped = RestoreText.applyToAll(all, replaced, byHand, RestoreChoice.Skip)
        assertEquals(RestoreChoice.Replace, skipped[binned.id])
        assertNull(skipped[kept.id])
        assertEquals(RestoreChoice.Skip, skipped[kept2.id])
        assertEquals(RestoreChoice.Skip, skipped[binned2.id])
    }

    @Test fun preferencesAreNamedInPlainWords() {
        for (key in RESTORABLE_SETTINGS) {
            val label = RestoreText.preference(key)
            assertNotEquals(RestoreText.OTHER_PREFERENCE, label, key)
            assertFalse(key in label)
        }
        assertEquals("Theme, Other app preference, Pens",
            RestoreText.preferences(listOf("ui.theme", "ui.somethingNew", "pens.config.x", "pens.current")))
    }

    @Test fun theResultSaysWhatEndedUpInTrash() {
        assertEquals("Restored 2 notebooks. 1 of them is in Trash.",
            RestoreText.done(RestoreOutcome(2, 0), items, emptyMap()))
        assertEquals("Moved 1 notebook back from Trash.",
            RestoreText.done(RestoreOutcome(0, 1), listOf(binned), mapOf(binned.id to RestoreChoice.MoveFromTrash)))
        assertEquals("Restored 3 notebooks. 2 of them are in Trash.",
            RestoreText.done(RestoreOutcome(3, 0), items, mapOf(binned.id to RestoreChoice.Replace)))
        assertEquals("Restored preferences.", RestoreText.done(RestoreOutcome(0, 0), listOf(kept), emptyMap()))
    }
}
