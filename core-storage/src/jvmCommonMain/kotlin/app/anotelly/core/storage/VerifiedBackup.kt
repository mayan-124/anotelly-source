package app.anotelly.core.storage

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Finish the ordinary backup and verify the user-selected provider's actual bytes before reporting success. */
fun Backup.writeVerified(
    store: NoteStore, pdf: (String) -> InputStream?,
    output: () -> OutputStream, reopen: () -> InputStream,
): Int {
    val sent = MessageDigest.getInstance("SHA-256")
    var sentBytes = 0L
    val sink = object : DigestOutputStream(output(), sent) {
        override fun write(value: Int) {
            super.write(value)
            sentBytes++
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            super.write(bytes, offset, length)
            sentBytes += length
        }
    }
    val books = sink.use { write(store, pdf, it) } // close/flush before asking the provider to reopen
    val observed = MessageDigest.getInstance("SHA-256")
    var readBytes = 0L
    val matches = try {
        reopen().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n == 0) throw IOException("No data returned while reading backup.")
                if (n > sentBytes - readBytes) return@use false
                observed.update(buffer, 0, n)
                readBytes += n
            }
            readBytes == sentBytes && sent.digest().contentEquals(observed.digest())
        }
    } catch (e: InterruptedIOException) {
        throw e
    } catch (e: IOException) {
        throw IOException("The backup was written, but the chosen destination could not be read back to verify it.", e)
    } catch (e: SecurityException) {
        throw IOException("The backup was written, but the chosen destination did not allow verification.", e)
    }
    if (!matches) throw IOException("The saved backup does not match what was written. Try a different destination.")
    return books
}
