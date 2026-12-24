package app.anotelly.core.storage

import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.format.StrokeCodec
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Dedicated directory. Only the derived word records are stored in clear text. */
class FileSearchCache(private val root: File, private val reader: String) : SearchCache {
    private fun sha() = MessageDigest.getInstance("SHA-256")
    private fun hash(parts: List<String>, strokes: List<Stroke> = emptyList()): String {
        val digest = sha()
        fun append(bytes: ByteArray) {
            for (shift in 24 downTo 0 step 8) digest.update((bytes.size ushr shift).toByte())
            digest.update(bytes)
        }
        append(parts.size.toString().toByteArray())
        parts.forEach { append(it.toByteArray()) }
        strokes.forEach {
            append(it.startMs.toString().toByteArray())
            append(StrokeCodec.encodeStroke(it))
        }
        return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }

    override fun revision(strokes: List<Stroke>, options: List<String>) = hash(listOf(reader) + options, strokes)
    private fun key(book: String, page: String) = hash(listOf(book, page)) + ".idx"
    private fun files() = root.listFiles { _, name -> NAME.matches(name) }.orEmpty()

    // A broken cache must never prevent a live search.
    private inline fun <T> attempt(block: () -> T): T? = try { block() }
        catch (_: IOException) { null }
        catch (_: SecurityException) { null }
        catch (_: IllegalArgumentException) { null }

    override fun read(book: String, page: String, revision: String): List<CachedWord>? = attempt {
        val name = key(book, page)
        val file = File(root, name)
        val length = file.length()
        if (length !in 33L..LIMIT) return@attempt null
        val body = ByteArray(length.toInt() - 32)
        DataInputStream(file.inputStream().buffered()).use { input ->
            val checksum = ByteArray(32)
            input.readFully(checksum)
            input.readFully(body)
            require(input.read() == -1 && checksum.contentEquals(sha().digest(body)))
        }
        DataInputStream(body.inputStream()).use { input ->
            if (input.readUTF() != name || input.readUTF() != revision) return@attempt null
            val words = List(input.readInt().also { require(it in 0..MAX_WORDS) }) {
                val text = input.readUTF().also { require(it.isNotBlank()) }
                val alternatives = List(input.readUnsignedByte().also { require(it <= 16) }) { input.readUTF() }
                val r = Rect(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat())
                require(r.left <= r.right && r.top <= r.bottom &&
                    listOf(r.left, r.top, r.right, r.bottom).all { it.isFinite() })
                CachedWord(text, alternatives, r)
            }
            require(input.read() == -1)
            words
        }
    }

    override fun write(book: String, page: String, revision: String, words: List<CachedWord>) {
        attempt {
            require(words.size <= MAX_WORDS)
            val name = key(book, page)
            val buffer = ByteArrayOutputStream()
            DataOutputStream(buffer).use { out ->
                out.writeUTF(name)
                out.writeUTF(revision)
                out.writeInt(words.size)
                for (word in words) {
                    out.writeUTF(word.text)
                    require(word.alternatives.size <= 16)
                    out.writeByte(word.alternatives.size)
                    word.alternatives.forEach(out::writeUTF)
                    with(word.bounds) {
                        out.writeFloat(left)
                        out.writeFloat(top)
                        out.writeFloat(right)
                        out.writeFloat(bottom)
                    }
                    require(buffer.size() + 32 <= LIMIT)
                }
            }
            val body = buffer.toByteArray()
            root.mkdirs()
            val tmp = File.createTempFile("idx", ".tmp", root)
            try {
                tmp.outputStream().use {
                    it.write(sha().digest(body))
                    it.write(body)
                }
                Files.move(tmp.toPath(), File(root, name).toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                tmp.delete()
            }
            val all = files()
            if (all.size > 512) all.sortedBy { it.lastModified() }.take(all.size - 512).forEach { it.delete() }
        }
    }

    override fun clear() {
        attempt { files().forEach { it.delete() } }
    }

    private companion object {
        val NAME = Regex("[0-9a-f]{64}[.]idx")
        const val MAX_WORDS = 10000
        const val LIMIT = 1024L * 1024
    }
}
