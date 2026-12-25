package app.anotelly.core.storage

import app.anotelly.core.model.format.FormatException
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-based and authenticated encryption, all from the platform: AES-256-GCM, RSA-3072 with OAEP, PBKDF2 with SHA-256. */
internal object Seal {
    const val ROUNDS = 310_000
    private val random = SecureRandom()
    fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)

    /** nonce (12) then the text with its tag. [about] is checked but not secret. */
    fun lock(key: ByteArray, plain: ByteArray, about: ByteArray): ByteArray {
        val nonce = bytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); updateAAD(about) }
        return nonce + c.doFinal(plain)
    }

    /** Null when the key is wrong or anything was changed. */
    fun unlock(key: ByteArray, sealed: ByteArray, about: ByteArray): ByteArray? = if (sealed.size < 28) null else try {
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12)); updateAAD(about); doFinal(sealed, 12, sealed.size - 12) }
    } catch (_: java.security.GeneralSecurityException) { null }

    fun stretch(passcode: String, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(passcode.toCharArray(), salt, rounds.coerceIn(10_000, 5_000_000), 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
}

class JvmVault(private val store: NoteStore, private val pdfFor: (String) -> File, private val rounds: Int = Seal.ROUNDS) : VaultEngine {
    /** Everything needed to open with the passcode, none of it secret by itself. */
    private data class Header(val public: String, val salt: String, val rounds: Int, val private: String) {
        fun write() = listOf("1", public, salt, rounds.toString(), private).joinToString("|")
    }

    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
    private fun raw(s: String) = java.util.Base64.getDecoder().decode(s)
    private fun header(): Header? = store.getSetting(KEY)?.let(::parse)
    private fun parse(t: String): Header? = t.split('|').takeIf { it.size == 5 && it[0] == "1" }?.let { p -> p[3].toIntOrNull()?.let { Header(p[1], p[2], it, p[4]) } }

    override fun exists() = header() != null

    private fun wrap(private: ByteArray, public: ByteArray, passcode: String): Header {
        val salt = Seal.bytes(16)
        return Header(b64(public), b64(salt), rounds, b64(Seal.lock(Seal.stretch(passcode, salt, rounds), private, WRAP)))
    }

    override fun create(passcode: String): ByteArray {
        check(!exists()) { "A passcode exists already" }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        store.putSetting(KEY, wrap(pair.private.encoded, pair.public.encoded, passcode).write())
        return pair.private.encoded
    }

    private fun openHeader(h: Header, passcode: String) = Seal.unlock(Seal.stretch(passcode, raw(h.salt), h.rounds), raw(h.private), WRAP)
    override fun unlock(passcode: String): ByteArray? = header()?.let { openHeader(it, passcode) }
    override fun change(key: ByteArray, passcode: String) {
        val h = checkNotNull(header())
        store.putSetting(KEY, wrap(key, raw(h.public), passcode).write())
    }

    // Block: "ANS1", header text, wrapped data key, sealed archive.
    override fun seal(id: String) {
        val h = checkNotNull(header()) { "No passcode" }
        val pdf = pdfFor(id)
        val archive = ByteArrayOutputStream().also { out -> NotebookArchive.write(store, id, { pdf.takeIf { it.isFile }?.inputStream() }, out) }.toByteArray()
        // Never throw the readable copy away for something that cannot be read back.
        val check = validateNotebook(id, archive)
        if (pdf.isFile) require(check.pdf?.size?.toLong() == pdf.length()) { "The PDF could not be locked with the notebook" }
        val dataKey = Seal.bytes(32)
        val rsa = Cipher.getInstance(RSA).apply { init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(raw(h.public)))) }
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run { write(MAGIC); part(h.write().encodeToByteArray()); part(rsa.doFinal(dataKey)); part(Seal.lock(dataKey, archive, id.encodeToByteArray())) }
        store.replaceWithSealed(id, out.toByteArray())
        if (pdf.isFile) { runCatching { pdf.outputStream().use { it.write(ByteArray(minOf(pdf.length(), 1L shl 20).toInt())) } }; pdf.delete() }
    }

    private class Block(val header: Header, val dataKey: ByteArray, val body: ByteArray)
    private fun DataOutputStream.part(b: ByteArray) { writeInt(b.size); write(b) }
    private fun DataInputStream.part(): ByteArray { val n = readInt(); if (n < 0 || n > available()) throw FormatException("Damaged locked notebook"); return ByteArray(n).also(::readFully) }
    private fun block(id: String): Block? {
        val data = store.sealedBlock(id) ?: return null
        return DataInputStream(data.inputStream()).run {
            val m = ByteArray(4).also(::readFully)
            if (!m.contentEquals(MAGIC)) throw FormatException("Not a locked notebook")
            Block(parse(part().decodeToString()) ?: throw FormatException("Damaged locked notebook"), part(), part())
        }
    }

    override fun open(id: String, key: ByteArray): Boolean {
        val b = block(id) ?: return true
        val dataKey = try {
            Cipher.getInstance(RSA).run { init(Cipher.DECRYPT_MODE, KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key))); doFinal(b.dataKey) }
        } catch (_: java.security.GeneralSecurityException) { return false }
        val archive = Seal.unlock(dataKey, b.body, id.encodeToByteArray()) ?: return false
        val c = validateNotebook(id, archive)
        c.pdf?.let { pdfFor(id).writeWhole(it) }
        store.unsealInto(c.state, c.log)
        return true
    }

    override fun keyFor(id: String, passcode: String): ByteArray? = block(id)?.let { openHeader(it.header, passcode) }
    override fun release(id: String) { store.dropSealed(id) }

    companion object {
        const val KEY = "local.vault.v1"
        private val MAGIC = "ANS1".encodeToByteArray()
        private val WRAP = "anotelly vault".encodeToByteArray()
        private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    }
}
