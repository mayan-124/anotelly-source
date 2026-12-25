package app.anotelly.core.storage

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Writes [bytes] so that the file holds all of them or is as it was before: into a file beside it, then a rename.
 * An app closed half way through must not leave half a PDF that is taken for the whole one from then on.
 */
fun File.writeWhole(bytes: ByteArray) {
    val folder = absoluteFile.parentFile
    if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("The folder cannot be made.")
    val part = File.createTempFile("writing-", ".part", folder)
    try {
        part.outputStream().use { it.write(bytes); it.fd.sync() }
        try { Files.move(part.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(part.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING) }
    } finally { part.delete() }
}
