package app.anotelly.core.storage

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val PATH = Regex("[A-Za-z0-9._-]{1,120}(/[A-Za-z0-9._-]{1,120}){0,3}")
private fun checked(path: String): String { if (!PATH.matches(path) || path.split('/').any { it.all { c -> c == '.' } }) throw IOException("Bad name"); return path }

/** An ordinary folder, usually one that OneDrive, Google Drive, Dropbox or Syncthing copies to the other device. */
class FolderPlace(private val root: File) : SyncPlace {
    init { if (!root.isDirectory && !root.mkdirs()) throw SyncException("The sync folder is not there. Is the drive connected?") }
    private fun at(path: String) = File(root, checked(path))
    override fun list(dir: String): List<String> = at(dir).list()?.filter { !it.endsWith(TMP) && PATH.matches(it) }?.sorted().orEmpty()
    override fun read(path: String): ByteArray? = at(path).takeIf { it.isFile }?.readBytes()
    override fun write(path: String, data: ByteArray) {
        val f = at(path); f.parentFile?.mkdirs()
        val t = File(f.parentFile, f.name + TMP)
        t.writeBytes(data)
        try { Files.move(t.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(t.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }
    override fun delete(path: String) { at(path).delete() }
    private companion object { const val TMP = ".part" }
}

/**
 * Both ends of a Wi-Fi link. The pairing code is stretched into a key; each connection mixes in two fresh numbers, and every message is sealed with
 * its own counter, so nothing can be read, changed, repeated or guessed by another device in the network.
 */
internal class Link(private val socket: Socket, key: ByteArray, theirs: ByteArray, mine: ByteArray, private val server: Boolean) : Closeable {
    private val session = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); if (server) { update(theirs); update(mine) } else { update(mine); update(theirs) }; doFinal() }
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream().buffered())
    private var sent = 0L; private var got = 0L
    private fun about(fromServer: Boolean, n: Long) = ByteBuffer.allocate(9).put(if (fromServer) 1 else 0).putLong(n).array()

    fun send(b: ByteArray) { val s = Seal.lock(session, b, about(server, sent++)); output.writeInt(s.size); output.write(s); output.flush() }
    fun receive(): ByteArray {
        val n = input.readInt()
        // Before the first message that opens with the code, a few bytes are all the PC will take from a stranger.
        if (n !in 28..(if (server && got == 0L) FIRST else MAX)) throw IOException("Bad message")
        return Seal.unlock(session, ByteArray(n).also(input::readFully), about(!server, got++)) ?: throw SyncException("The pairing code does not fit.")
    }
    override fun close() = socket.close()

    companion object {
        const val PORT = 47630
        const val MAX = 200_000_000
        private const val FIRST = 4096
        val HELLO = "ANW1".encodeToByteArray()
        const val ROUNDS = 120_000
        private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        /** Twelve letters and figures that cannot be mixed up: sixty bits. */
        fun newCode(): String = Seal.bytes(12).joinToString("") { LETTERS[(it.toInt() and 31)].toString() }.chunked(4).joinToString("-")
        fun tidy(code: String) = code.uppercase().filter { it in LETTERS }
        fun key(code: String, salt: ByteArray) = Seal.stretch(tidy(code), salt, ROUNDS)
    }
}

/** Runs on the PC: lends [root] to devices that know [code]. */
class WifiServer(private val root: SyncPlace, code: String, port: Int = Link.PORT, private val onUse: () -> Unit = {}) : Closeable {
    private val salt = Seal.bytes(16)
    private val key = Link.key(code, salt)
    private val listener = ServerSocket().apply { reuseAddress = true; try { bind(InetSocketAddress(port)) } catch (_: IOException) { bind(InetSocketAddress(0)) } }
    val port: Int get() = listener.localPort
    @Volatile private var bad = 0
    /** One thread each: a device that opens connections without end must not use up the PC. */
    private val room = java.util.concurrent.Semaphore(8)

    init { Thread({ while (!listener.isClosed) { val s = try { listener.accept() } catch (_: IOException) { break }; if (!room.tryAcquire()) { runCatching { s.close() }; continue }; Thread({ try { serve(s) } finally { room.release() } }, "anotelly-sync").apply { isDaemon = true }.start() } }, "anotelly-sync-door").apply { isDaemon = true }.start() }

    private fun serve(s: Socket) = s.use {
        try {
            // A stranger gets five seconds to say hello; a paired device may take its time between questions.
            s.soTimeout = 5_000
            // Guessing gets slower with every wrong code.
            if (bad > 5) Thread.sleep(minOf(20_000L, 500L shl minOf(bad - 5, 6)))
            val head = ByteArray(20); DataInputStream(s.getInputStream()).readFully(head)
            if (!head.copyOf(4).contentEquals(Link.HELLO)) return@use
            val mine = Seal.bytes(16)
            s.getOutputStream().run { write(salt); write(mine); flush() }
            val link = Link(s, key, head.copyOfRange(4, 20), mine, server = true)
            s.soTimeout = 30_000
            while (true) {
                val m = try { link.receive() } catch (e: SyncException) { bad++; return@use } catch (_: EOFException) { return@use }
                bad = 0; onUse()
                val cut = m.indexOf('\n'.code.toByte()).let { if (it < 0) m.size else it }
                val (what, path) = m.copyOf(cut).decodeToString().let { it.take(1) to it.drop(1) }
                link.send(try {
                    synchronized(root) { when (what) {
                        "L" -> OK + root.list(checked(path)).joinToString("\n").encodeToByteArray()
                        "R" -> root.read(checked(path))?.let { OK + it } ?: NONE
                        "W" -> { root.write(checked(path), m.copyOfRange(cut + 1, m.size)); OK }
                        "D" -> { root.delete(checked(path)); OK }
                        "H" -> OK
                        else -> FAIL
                    } }
                } catch (_: IOException) { FAIL })
            }
        } catch (_: Exception) { }
    }
    override fun close() = listener.close()

    companion object {
        const val PORT = Link.PORT
        internal val OK = byteArrayOf(1); internal val NONE = byteArrayOf(0); internal val FAIL = byteArrayOf(2)
        /** The addresses other devices in this network can use. */
        fun addresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }.sortedBy { n -> if (listOf("wi-fi", "wlan", "wireless").any { it in n.displayName.lowercase() }) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }.filter { it is java.net.Inet4Address && it.isSiteLocalAddress }.map(InetAddress::getHostAddress).distinct()
        }.getOrDefault(emptyList())
    }
}

/** The PC's folder as seen from the tablet. [address] is `192.168.1.20` or `192.168.1.20:47630`. */
class WifiPlace(address: String, code: String) : SyncPlace {
    private val link: Link
    init {
        val host = address.trim().substringBeforeLast(':', address.trim()); val port = address.trim().substringAfterLast(':', "").toIntOrNull() ?: Link.PORT
        val s = Socket()
        link = try {
            s.connect(InetSocketAddress(host, port), 5000); s.soTimeout = 60_000
            val mine = Seal.bytes(16)
            s.getOutputStream().run { write(Link.HELLO + mine); flush() }
            val head = ByteArray(32); DataInputStream(s.getInputStream()).readFully(head)
            Link(s, Link.key(code, head.copyOf(16)), head.copyOfRange(16, 32), mine, server = false)
        } catch (e: IOException) { s.close(); throw SyncException("The PC did not answer. Check that Anotelly is open there with Wi-Fi sync on, and that both are in the same network.") }
        catch (e: IllegalArgumentException) { s.close(); throw SyncException("That is not an address.") }
        try { ask("H", "") } catch (e: IOException) { close(); throw SyncException("The pairing code does not fit.") }
    }
    private fun ask(what: String, path: String, body: ByteArray? = null): ByteArray? {
        val head = (what + path).encodeToByteArray()
        link.send(if (body == null) head else head + '\n'.code.toByte() + body)
        val r = link.receive()
        return when (r.firstOrNull()?.toInt()) { 1 -> r.copyOfRange(1, r.size); 0 -> null; else -> throw IOException("The PC could not do that.") }
    }
    override fun list(dir: String) = ask("L", dir)?.decodeToString()?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
    override fun read(path: String) = ask("R", path)
    override fun write(path: String, data: ByteArray) { ask("W", path, data) }
    override fun delete(path: String) { ask("D", path) }
    override fun close() = link.close()
}
/** A new pairing code. */
fun newPairingCode(): String = Link.newCode()
