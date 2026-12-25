package app.anotelly.core.storage

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class SafeFilesTest {
    private fun NoteStore.pdfBook() = createNotebook("Book", pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize.A4))

    @Test fun aNotebookWhosePdfIsMissingIsStillBackedUpAndRestored() {
        val store = JvmStore.open(null); val id = store.pdfBook(); val other = store.createNotebook("Plain")
        val out = ByteArrayOutputStream()
        assertEquals(2, Backup.write(store, { null }, out), "one missing PDF must not stop the backup")
        val fresh = JvmStore.open(null)
        assertEquals(2, Backup.restore(fresh, out.toByteArray().inputStream()) { _, _ -> error("there is no PDF to save") }.restored)
        assertEquals(setOf(id, other), fresh.notebooks().map { it.id }.toSet())
    }

    @Test fun restoringSuchABackupKeepsThePdfThatIsHere() {
        val store = JvmStore.open(null); val id = store.pdfBook()
        val out = ByteArrayOutputStream(); Backup.write(store, { null }, out)
        val folder = java.nio.file.Files.createTempDirectory("anotelly").toFile(); val pdf = File(folder, "$id.pdf"); pdf.writeText("%PDF-1.4 kept")
        RestorePlan.inspect(store, out.toByteArray().inputStream()).use { it.applyFiles(store, mapOf(id to RestoreChoice.Replace), false) { pdf } }
        assertEquals("%PDF-1.4 kept", pdf.readText()); folder.deleteRecursively()
    }

    @Test fun aNewDeviceIdSendsItsEditsAgain() {
        val store = JvmStore.open(null); val before = store.deviceId
        store.putSetting("sync.out.abc", "500"); store.putSetting("sync.in.abc", "x")
        assertNotEquals(before, store.renewDeviceId())
        assertNull(store.getSetting("sync.out.abc")); assertEquals("x", store.getSetting("sync.in.abc"))
    }

    @Test fun aFileIsWrittenWholeAndLeavesNothingBeside() {
        val folder = java.nio.file.Files.createTempDirectory("anotelly").toFile(); val file = File(folder, "a/b.pdf")
        file.writeWhole(byteArrayOf(1, 2, 3)); file.writeWhole(byteArrayOf(4, 5))
        assertContentEquals(byteArrayOf(4, 5), file.readBytes()); assertEquals(listOf("b.pdf"), file.parentFile.list()!!.toList()); folder.deleteRecursively()
    }
}
