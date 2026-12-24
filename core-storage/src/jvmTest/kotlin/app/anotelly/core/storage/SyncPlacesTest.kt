package app.anotelly.core.storage

import java.io.File
import java.io.IOException
import java.net.Socket
import kotlin.test.*

class SyncPlacesTest {
    private val dir = File.createTempFile("sync", "").let { it.delete(); it }
    @AfterTest fun clean() { dir.deleteRecursively() }

    private fun works(p: SyncPlace) {
        assertEquals(emptyList(), p.list("books")); assertNull(p.read("books/a/1.ops"))
        val big = ByteArray(300_000) { it.toByte() }
        p.write("books/a/1.ops", big); p.write("books/a/2.ops", ByteArray(0)); p.write("books/a/1.ops", big)
        assertEquals(listOf("1.ops", "2.ops"), p.list("books/a")); assertContentEquals(big, p.read("books/a/1.ops")); assertEquals(0, p.read("books/a/2.ops")!!.size)
        p.delete("books/a/2.ops"); assertEquals(listOf("1.ops"), p.list("books/a"))
        for (bad in listOf("../x", "/etc/passwd", "a/../../b", "a\\b", "c:x", "", "..")) assertFailsWith<IOException>(bad) { p.read(bad) }
    }

    @Test fun aFolderKeepsWholeFilesAndNothingOutsideIt() = works(FolderPlace(dir))

    @Test fun wifiCarriesTheSameThingsAndRefusesAWrongCode() {
        val code = newPairingCode(); assertTrue(Regex("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}").matches(code))
        WifiServer(FolderPlace(dir), code, port = 0).use { s ->
            val at = "127.0.0.1:${s.port}"
            // Typed carelessly, it still fits.
            WifiPlace(" $at ", code.lowercase().replace("-", " ")).run { works(this); close() }
            assertEquals("The pairing code does not fit.", assertFailsWith<SyncException> { WifiPlace(at, newPairingCode()) }.message)
            // Someone who only listens or sends rubbish learns nothing.
            Socket("127.0.0.1", s.port).use { it.getOutputStream().write("GET /books HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()); it.soTimeout = 2000; assertEquals(-1, it.getInputStream().read()) }
        }
        assertFailsWith<SyncException> { WifiPlace("127.0.0.1:1", code) }
    }
}
