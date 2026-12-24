package app.anotelly.core.storage

import java.io.*
import kotlin.test.*

class ScheduledArchiveTest {
    @Test fun readableButDifferentBackupDoesNotRetireVerifiedCopy() {
        val store = JvmStore.open(null) { 1L }
        val id = store.createNotebook("Before")
        val copies = linkedMapOf<String, ByteArray>()
        val opens = mutableMapOf<String, Int>()
        var newest = ""
        var replacement: ByteArray? = null
        var addZipComment = false
        val folder = object : ArchiveFolder {
            override fun create(name: String): String {
                newest = name
                copies[name] = byteArrayOf()
                return name
            }
            override fun open(handle: String): InputStream {
                opens[handle] = (opens[handle] ?: 0) + 1
                val bytes = replacement?.takeIf { handle == newest } ?: copies.getValue(handle)
                if (handle == newest && addZipComment) {
                    // Append a valid end-of-central-directory comment without changing any entries.
                    val end = bytes.size - 22
                    check(bytes.copyOfRange(end, end + 4).contentEquals(byteArrayOf(0x50, 0x4b, 5, 6)))
                    check(bytes[bytes.size - 2] == 0.toByte() && bytes.last() == 0.toByte())
                    val comment = "provider comment".encodeToByteArray()
                    return (bytes + comment).apply { this[bytes.size - 2] = comment.size.toByte() }.inputStream()
                }
                return bytes.inputStream()
            }
            override fun output(handle: String): OutputStream = object : ByteArrayOutputStream() {
                override fun close() { copies[handle] = toByteArray() }
            }
            override fun remove(handle: String) { copies.remove(handle) }
        }

        store.writeScheduledArchive(folder, keep = 1, pdf = { null })
        val verifiedHandle = newest
        val verifiedBytes = copies.getValue(verifiedHandle)
        val previousLedger = store.getSetting("auto.copies")
        store.renameNotebook(id, "After")
        replacement = verifiedBytes // valid ZIP, but a stale read of the just-written destination

        val result = assertFailsWith<IOException> { store.writeScheduledArchive(folder, keep = 1, pdf = { null }) }
        assertTrue(result.message.orEmpty().contains("did not match"))
        assertEquals(previousLedger, store.getSetting("auto.copies"))
        assertContentEquals(verifiedBytes, copies.getValue(verifiedHandle))
        assertTrue(newest in copies) // mismatched provider output is not safe to remove
        assertEquals(1, opens[verifiedHandle])
        assertEquals(1, opens[newest])

        replacement = null
        addZipComment = true
        val extra = assertFailsWith<IOException> { store.writeScheduledArchive(folder, keep = 1, pdf = { null }) }
        assertTrue(extra.message.orEmpty().contains("did not match")) // validation passed; exact bytes did not
        assertEquals(previousLedger, store.getSetting("auto.copies"))
        assertContentEquals(verifiedBytes, copies.getValue(verifiedHandle))
        assertEquals(1, opens[verifiedHandle])
        assertEquals(1, opens[newest])
    }

    @Test fun interruptedLowSpaceMissingFolderAndRetention() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val db = JvmStore.open(null) { 1L }
            val id = db.createNotebook("Dummy")
            db.putSetting("auto.folder", "dummy")
            val folder = LocalArchiveFolder(dir)
            val other = File(dir, "unowned.zip").apply { writeText("unchanged") }
            repeat(4) { db.writeScheduledArchive(folder, 2, { null }) }
            assertEquals(3, dir.listFiles()!!.size)
            val broken = object : ArchiveFolder by folder {
                override fun output(handle: String) = object : OutputStream() {
                    override fun write(b: Int) { throw IOException("No space") }
                }
            }
            assertFailsWith<IOException> { db.writeScheduledArchive(broken, 1, { null }) }
            assertEquals(3, dir.listFiles()!!.size)
            assertFails { db.writeScheduledArchive(LocalArchiveFolder(dir.resolve("missing")), 1, { null }) }
            val target = JvmStore.open(null) { 1L }
            dir.listFiles()!!.first { it != other }.inputStream().use { stream ->
                Backup.restore(target, stream) { _, _ -> fail() }
            }
            assertEquals("Dummy", target.load(id).state.meta.title)
            assertNull(target.getSetting("auto.folder"))
            assertEquals("unchanged", other.readText())
            dir.resolve(".git").mkdir()
            assertFails { db.writeScheduledArchive(folder, 1, { null }) }
        } finally { dir.deleteRecursively() }
    }
}
