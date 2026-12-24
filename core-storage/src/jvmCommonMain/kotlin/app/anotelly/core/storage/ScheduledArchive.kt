package app.anotelly.core.storage

import java.io.*
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID

/** Destinations must create exclusively. Handles are local only and never exported. */
interface ArchiveFolder {
    fun create(name: String): String
    fun open(handle: String): InputStream
    fun output(handle: String): OutputStream
    fun remove(handle: String)
}

private fun InputStream.checksum(): String = use {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(65536)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        md.update(buf, 0, n)
    }
    md.digest().checksumHex()
}

private fun ByteArray.checksumHex(): String = joinToString("") { "%02x".format(it) }

class LocalArchiveFolder(folder: File) : ArchiveFolder {
    private val root = folder.canonicalFile
    private fun resolve(name: String): File {
        require(Regex("anotelly-auto-[a-f0-9-]{36}[.]zip").matches(name))
        require(root.isDirectory && generateSequence(root) { it.parentFile }.none { File(it, ".git").exists() })
        val file = File(root, name)
        require(file.canonicalFile == file)
        return file
    }
    override fun create(name: String): String {
        if (!resolve(name).createNewFile()) throw IOException("Backup already exists")
        return name
    }
    override fun open(handle: String) = resolve(handle).inputStream()
    override fun output(handle: String) = resolve(handle).outputStream()
    override fun remove(handle: String) { check(resolve(handle).delete()) }
}

fun NoteStore.writeScheduledArchive(
    folder: ArchiveFolder, keep: Int, pdf: (String) -> InputStream?, cache: File? = null,
) {
    require(keep in 1..30)
    val ledger = "auto.copies"
    val previous = getSetting(ledger).orEmpty().lines().filter { it.isNotEmpty() }
    val handle = folder.create("anotelly-auto-" + UUID.randomUUID() + ".zip")
    require(handle.isNotBlank() && '\n' !in handle && '\r' !in handle && '\t' !in handle)
    val sent = MessageDigest.getInstance("SHA-256")
    val observed = MessageDigest.getInstance("SHA-256")
    try {
        DigestOutputStream(folder.output(handle), sent).use { Backup.write(this, pdf, it) }
        // Inspect copies this stream to EOF before checking the ZIP: this hash covers those exact bytes.
        DigestInputStream(folder.open(handle), observed).use { RestorePlan.inspect(this, it, cache).close() }
    } catch (failure: Throwable) {
        runCatching { folder.remove(handle) }
        throw failure
    }
    val fingerprint = observed.digest()
    // The provider may have returned a different, valid ZIP. Leave it untracked and keep every prior backup.
    if (!sent.digest().contentEquals(fingerprint)) {
        throw IOException("The new scheduled backup did not match what was written. Older backups were kept.")
    }
    val all = listOf("${fingerprint.checksumHex()}\t$handle") + previous
    putSetting(ledger, all.joinToString("\n"))
    val retained = all.take(keep).toMutableList()
    for (record in all.drop(keep)) {
        val old = record.substringAfter('\t')
        try {
            if (folder.open(old).checksum() == record.substringBefore('\t')) folder.remove(old)
        } catch (_: FileNotFoundException) { /* already absent */ }
        catch (_: Exception) { retained.add(record) }
    }
    putSetting(ledger, retained.joinToString("\n"))
    check(retained.size <= keep) { "Could not retire older backups" }
}

/** Opens the newest automatic backup and reads all of it, as a restore would. Changes nothing. Null when there is none. */
fun NoteStore.testNewestArchive(folder: ArchiveFolder, cache: File? = null): BackupTest? {
    val record = getSetting("auto.copies").orEmpty().lines().firstOrNull { '\t' in it } ?: return null
    val handle = record.substringAfter('\t'); val hash = MessageDigest.getInstance("SHA-256"); var bytes = 0L
    val counted = object : FilterInputStream(DigestInputStream(folder.open(handle), hash)) {
        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytes += it }
    }
    return counted.use { input ->
        RestorePlan.inspect(this, input, cache).use { plan ->
            if (hash.digest().checksumHex() != record.substringBefore('\t')) throw IOException("The backup file was changed since it was written.")
            val here = notebooks(); val items = plan.items.associateBy { it.id }; val sealed = sealedIds()
            BackupTest(plan.count + plan.lockedCount, here.filter { it.id !in items && it.id !in sealed }.map { it.title }, here.filter { n -> items[n.id]?.let { it.localEditedAt != null && it.localEditedAt > it.backupEditedAt } == true }.map { it.title }, bytes)
        }
    }
}
