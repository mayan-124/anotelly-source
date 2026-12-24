package app.anotelly.core.storage

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import java.io.*
import java.security.MessageDigest
import java.util.zip.*
import kotlin.test.*

class RestorePlanTest {
    private fun database() = JvmStore.open(null) { 1L }
    private fun save(store: NoteStore) = ByteArrayOutputStream().also { buffer ->
        Backup.write(store, { "%PDF-Dummy".byteInputStream() }, buffer)
    }.toByteArray()

    @Test fun trashRestoreExpiryNeverAndReopen() {
        var now = 1L
        val src = JvmStore.open(null) { now }
        val id = src.createNotebook("Dummy")
        assertTrue(src.trashed().isEmpty())
        src.trash(id)
        assertTrue(src.searchTitles("Dummy").isEmpty())
        val target = JvmStore.open(null) { now }
        RestorePlan.inspect(target, save(src).inputStream()).use { it.apply(target, emptyMap(), false) { _, _ -> fail() } }
        assertTrue(target.notebooks().isEmpty())
        assertEquals(id, target.trashed().single().id)
        target.untrash(id)
        assertEquals("Dummy", target.load(id).state.meta.title)
        target.trash(id)
        now += 30 * 86_400_000L - 1
        assertTrue(target.purgeTrash().isEmpty())
        now++
        target.putSetting("local.trash.days", "0")
        assertTrue(target.purgeTrash().isEmpty())
        target.putSetting("local.trash.days", "30")
        assertEquals(listOf(id), target.purgeTrash())
        assertNull(target.summary(id))
    }

    @Test fun restoreSkipsTrashedNotebooksButRecoversPurgedOnes() {
        val store = database()
        val id = store.createNotebook("Dummy")
        val bytes = save(store)
        fun restore(choices: Map<String, RestoreChoice> = emptyMap()) = RestorePlan.inspect(store, bytes.inputStream()).use {
            it.apply(store, choices, false) { _, _ -> fail() }.restored
        }
        store.trash(id)
        assertEquals(0, restore())
        assertEquals(id, store.trashed().single().id)
        assertEquals(1, restore(mapOf(id to RestoreChoice.Replace)))
        assertEquals(id, store.trashed().single().id)
        store.deleteNotebook(id)
        assertEquals(1, restore())
        assertEquals(id, store.notebooks().single().id)
        assertTrue(store.trashed().isEmpty())
    }

    @Test fun stablePdfIdentityAndInterruptedSwap() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val db = database()
            val id = db.createNotebook("Dummy", pdf = PdfRef("background.pdf", 1),
                pdfPageSizes = listOf(PageSize(600f, 800f)))
            val file = File(dir, "$id.pdf").apply { writeText("old") }
            val other = File(dir, "other.pdf").apply { writeText("other") }
            for (commit in listOf(false, true)) {
                val bytes = "new".toByteArray()
                val swap = PdfSwap.prepare(id, file, true, bytes)
                journal(db, listOf(swap), false)
                swap.install(bytes)
                if (commit) journal(db, listOf(swap), true)
                repeat(2) { recoverRestore(db) { file } }
                assertEquals(if (commit) "new" else "old", file.readText())
            }
            RestorePlan.inspect(db, save(db).inputStream()).use {
                it.applyFiles(db, mapOf(id to RestoreChoice.Replace), false) { file }
            }
            assertEquals(id, db.load(id).state.meta.id)
            assertEquals("other", other.readText())
            assertEquals(2, dir.listFiles()!!.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun pdfSwapHashesAcrossBuffersAndRejectsSameSizeTamper() {
        val dir = kotlin.io.path.createTempDirectory("anotelly-restore-hash-").toFile()
        try {
            val store = database()
            val id = store.createNotebook("Dummy", pdf = PdfRef("background.pdf", 1),
                pdfPageSizes = listOf(PageSize(600f, 800f)))
            val old = ByteArray(2 * 64 * 1024 + 17) { (it * 31).toByte() }
            val fresh = old.copyOf().apply { this[lastIndex] = (last() + 1).toByte() }
            val target = File(dir, "$id.pdf").apply { writeBytes(old) }
            val unrelated = File(dir, "unrelated.pdf").apply { writeText("Keep me") }
            fun oneShot(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }

            val swap = PdfSwap.prepare(id, target, true, fresh)
            assertEquals("$id,${swap.nonce},${oneShot(old)},${oneShot(fresh)}", swap.record)
            journal(store, listOf(swap), false)
            swap.install(fresh)

            val prior = File(dir, "${swap.nonce}.old")
            RandomAccessFile(prior, "rw").use {
                it.seek(old.lastIndex.toLong())
                it.write(fresh.last().toInt())
            }
            assertEquals(old.size.toLong(), prior.length())
            assertFailsWith<IOException> { recoverRestore(store) { target } }
            assertContentEquals(fresh, target.readBytes())
            assertTrue(prior.isFile)

            prior.writeBytes(old)
            repeat(2) { recoverRestore(store) { target } }
            assertContentEquals(old, target.readBytes())
            assertEquals("Keep me", unrelated.readText())
            assertEquals(setOf(target.name, unrelated.name), dir.list()!!.toSet())
        } finally { dir.deleteRecursively() }
    }

    @Test fun previewKeepsLocalAndFiltersPreferences() {
        val src = database()
        val id = src.createNotebook("Original")
        src.putSetting("ui.theme", "dark")
        // Keys, codes, visited pages and what belongs to one device never leave it, whatever they hold.
        val private = listOf("ai", "ai.chat.x", "web.history", "sync.code", "sync.address", "vault.tries", "auto.folder", "handwriting.hand", "tabs.v1", "input.pressureCurve", "pens.config.x|y")
        for (k in private) src.putSetting(k, "dummy-private")
        src.putSetting("pens.config.ink.fountain", "w=2"); src.putSetting("text.style", "bad\u0001value"); src.putSetting("bucket.config", "x".repeat(300_000))
        val bytes = save(src)
        val target = database()
        target.createNotebook("Local", id = id)
        target.putSetting("ui.theme", "light")
        RestorePlan.inspect(target, bytes.inputStream()).use { plan ->
            assertEquals(mapOf(id to "Original"), plan.conflicts)
            assertEquals(setOf("ui.theme", "pens.config.ink.fountain"), plan.settingNames.toSet())
            assertEquals(0, plan.apply(target, emptyMap(), false) { _, _ -> fail() }.restored)
            assertEquals("Local", target.summary(id)?.title)
            assertEquals("light", target.getSetting("ui.theme"))
            assertEquals(1, plan.apply(target, mapOf(id to RestoreChoice.Replace), true) { _, _ -> fail() }.restored)
        }
        assertEquals("Original", target.summary(id)?.title)
        assertEquals("dark", target.getSetting("ui.theme"))
        assertEquals("w=2", target.getSetting("pens.config.ink.fountain"))
        for (k in private) assertNull(target.getSetting(k), k)
        assertFalse("dummy-private" in java.util.zip.ZipInputStream(bytes.inputStream()).use { it.nextEntry; it.readBytes().decodeToString() })
    }

    @Test fun rejectTruncationDuplicateIdsAndStalePreview() {
        val src = database()
        val id = src.createNotebook("A")
        val bytes = save(src)
        val target = database()
        assertFails { RestorePlan.inspect(target, bytes.copyOf(bytes.size - 12).inputStream()) }
        val duplicate = ByteArrayOutputStream()
        ZipOutputStream(duplicate).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write("""{"backupVersion":1,"folders":[],"notebooks":["a","a"]}""".encodeToByteArray())
            zip.closeEntry()
        }
        assertFails { RestorePlan.inspect(target, duplicate.toByteArray().inputStream()) }
        RestorePlan.inspect(target, bytes.inputStream()).use { plan ->
            target.createNotebook("Newer", id = id)
            assertFails { plan.apply(target, emptyMap(), false) { _, _ -> fail() } }
        }
        assertEquals("Newer", target.summary(id)?.title)
    }

    @Test fun missingAssetOrHistoryIsRejectedBeforeRestore() {
        val src = database()
        val id = src.createNotebook("Asset")
        src.append(id, listOf(app.anotelly.core.model.oplog.Operation.PutAsset(
            app.anotelly.core.model.Asset("a", "image/png", byteArrayOf(1, 2, 3)))))
        val book = ByteArrayOutputStream()
        NotebookArchive.write(src, id, null, book)
        validateNotebook(id, book.toByteArray())
        for (missing in listOf("assets/a", "oplog.bin")) {
            val damaged = ByteArrayOutputStream()
            ZipOutputStream(damaged).use { out ->
                ZipInputStream(book.toByteArray().inputStream()).use { input ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        if (entry.name == missing) continue
                        out.putNextEntry(ZipEntry(entry.name))
                        input.copyTo(out)
                    }
                }
            }
            assertFails { validateNotebook(id, damaged.toByteArray()) }
        }
    }

    @Test fun legacyIndexAcceptsCompleteBooksAndRejectsMissingPdf() {
        val src = database()
        val id = src.createNotebook("PDF", pdf = PdfRef("background.pdf", 1),
            pdfPageSizes = listOf(PageSize(600f, 800f)))
        fun oldBackup(pdf: String?): ByteArray {
            val book = ByteArrayOutputStream()
            NotebookArchive.write(src, id, { pdf?.byteInputStream() }, book)
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("backup.json"))
                zip.write("""{"backupVersion":1,"folders":[]}""".encodeToByteArray())
                zip.putNextEntry(ZipEntry("notebooks/$id.anote"))
                zip.write(book.toByteArray())
            }
            return out.toByteArray()
        }
        val target = database()
        assertFails { RestorePlan.inspect(target, oldBackup(null).inputStream()) }
        RestorePlan.inspect(target, oldBackup("%PDF-Dummy").inputStream()).use { plan ->
            assertFailsWith<IOException> {
                plan.apply(target, emptyMap(), false) { _, _ -> throw IOException("No space left") }
            }
            assertTrue(target.notebooks().isEmpty())
            plan.apply(target, emptyMap(), false) { key, bytes ->
                assertEquals(id, key)
                assertEquals("%PDF-Dummy", bytes.decodeToString())
            }
            assertEquals("PDF", target.load(id).state.meta.title)
        }
    }

    @Test fun failedFileWriteRollsBackAllRowsAndFolders() {
        val src = database()
        val f = src.createFolder("School")
        for (title in listOf("First","Second")) src.createNotebook(title, folderId = f.id,
            pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize(600f, 800f)))
        val target = database()
        val local = target.createNotebook("Keep")
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val occupied = File(dir, "existing.pdf").apply { writeText("untouched") }
            var n = 0
            RestorePlan.inspect(target, save(src).inputStream()).use { plan ->
                assertFailsWith<IOException> {
                    plan.applyFiles(target, emptyMap(), false) { if (++n == 1) File(dir, "first.pdf") else occupied }
                }
            }
            assertEquals(2, n)
            assertEquals(listOf(local), target.notebooks().map { it.id })
            assertTrue(target.folders().isEmpty())
            assertEquals("untouched", occupied.readText())
            assertFalse(File(dir, "first.pdf").exists())
        } finally { dir.deleteRecursively() }
    }
}
