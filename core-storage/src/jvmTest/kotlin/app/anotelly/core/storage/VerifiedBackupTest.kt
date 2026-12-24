package app.anotelly.core.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VerifiedBackupTest {
    @Test fun manualBackupRequiresExactDeliveredBytes() {
        val store = JvmStore.open(null) { 1L }
        store.createNotebook("Synthetic notebook")
        var delivered: ByteArray? = null
        fun save(reopen: (ByteArray) -> InputStream): Int {
            delivered = null
            return Backup.writeVerified(store, { null }, {
                object : ByteArrayOutputStream() {
                    override fun close() {
                        super.close()
                        delivered = toByteArray()
                    }
                }
            }, { reopen(checkNotNull(delivered) { "Opened before output closed" }) })
        }

        assertEquals(1, save { bytes ->
            object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(len, 7))
            }
        })
        for (alter in listOf<(ByteArray) -> ByteArray>(
            { it.copyOf(it.size - 1) },
            { it.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() } },
            { it + 42.toByte() },
        )) {
            val mismatch = assertFailsWith<IOException> { save { alter(it).inputStream() } }
            assertTrue(mismatch.message.orEmpty().contains("does not match"))
        }
        assertTrue(assertFailsWith<IOException> { save { throw SecurityException("synthetic denial") } }
            .message.orEmpty().contains("did not allow verification"))
        assertTrue(assertFailsWith<IOException> { save { throw IOException("synthetic read failure") } }
            .message.orEmpty().contains("could not be read back"))
    }
}
