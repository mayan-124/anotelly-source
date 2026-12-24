package app.anotelly.core.storage

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

private const val KEY = "local.restore.pending"
private fun requireFile(ok: Boolean) {
    if (!ok) throw IOException("PDF restore conflict. Files retained for recovery.")
}
private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

/** Keep journal verification bounded even when the saved PDF is large. */
private fun hash(file: File): String = file.inputStream().use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count == -1) break
        digest.update(buffer, 0, count)
    }
    digest.digest().hex()
}

internal class PdfSwap(val id: String, val target: File, val nonce: UUID, val old: String, val fresh: String) {
    private val prior = File(target.parentFile, "$nonce.old")
    private val part = File(target.parentFile, "$nonce.part")
    val record get() = "$id,$nonce,$old,$fresh"

    companion object {
        fun prepare(id: String, target: File, replacingPdf: Boolean, bytes: ByteArray?): PdfSwap {
            target.parentFile?.mkdirs()
            requireFile(target.canonicalFile == File(target.absoluteFile.parentFile.canonicalFile, target.name))
            requireFile(!target.exists() || replacingPdf && target.isFile)
            val swap = PdfSwap(id, target, UUID.randomUUID(),
                if (target.exists()) hash(target) else "-", bytes?.let(::hash) ?: "-")
            requireFile(!swap.prior.exists() && !swap.part.exists())
            return swap
        }
    }

    fun retire() {
        if (old != "-" && !prior.exists()) {
            requireFile(hash(target) == old && target.renameTo(prior))
        }
    }

    fun install(bytes: ByteArray) {
        requireFile(part.createNewFile())
        part.outputStream().use { it.write(bytes); it.fd.sync() }
        retire()
        requireFile(!target.exists() && part.renameTo(target))
    }

    fun recover(committed: Boolean) {
        requireFile(target.canonicalFile == File(target.absoluteFile.parentFile.canonicalFile, target.name) && prior.canonicalFile == File(target.absoluteFile.parentFile.canonicalFile, prior.name) &&
            part.canonicalFile == File(target.absoluteFile.parentFile.canonicalFile, part.name))
        if (prior.exists()) requireFile(hash(prior) == old)
        if (committed) {
            requireFile(if (fresh == "-") !target.exists() else target.isFile && hash(target) == fresh)
            if (prior.exists()) requireFile(prior.delete())
        } else if (prior.exists() || old == "-") {
            if (target.exists()) requireFile(hash(target) == fresh && target.delete())
            if (prior.exists()) requireFile(prior.renameTo(target))
        }
        if (part.exists()) requireFile(part.isFile && part.delete())
    }
}

internal fun journal(store: NoteStore, files: List<PdfSwap>, committed: Boolean) {
    store.putSetting(KEY, files.joinToString("\n", "$committed\n") { it.record })
}

/** Only the local database can name recovery files. Never scan the user's directory. */
fun recoverRestore(store: NoteStore, pdfFor: (String) -> File) {
    val rows = store.getSetting(KEY)?.takeIf { it.isNotEmpty() }?.lines() ?: return
    val committed = rows.first().toBooleanStrict()
    for (line in rows.drop(1).filter { it.isNotEmpty() }) {
        val (id, nonce, old, fresh) = line.split(',')
        requireFile(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        PdfSwap(id, pdfFor(id), UUID.fromString(nonce), old, fresh).recover(committed)
    }
    store.putSetting(KEY, "")
}
