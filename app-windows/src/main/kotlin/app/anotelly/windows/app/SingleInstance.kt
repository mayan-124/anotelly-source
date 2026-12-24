package app.anotelly.windows.app

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Keeps one copy of the app per data folder. Two copies on one SQLite database lose edits when
 * both have the same notebook open (each writes its own snapshot), so:
 *
 *  - The first copy holds an operating-system lock on `instance.lock` in the data folder. The OS
 *    drops the lock when the process ends, however it ends, so a crash never leaves a stale lock.
 *  - A second copy (a double-clicked `.anote` file, or a second start) does not open a window.
 *    It drops a request file into `inbox/` ([forward]) and exits; the first copy picks requests
 *    up ([takeRequests]), brings its window to the front and opens the file.
 *
 * Plain files and no network socket: nothing listens on a port and a firewall never asks.
 * [NotebookLocks] is the second line: if a second copy runs anyway (the lock could not be taken,
 * for example on a share without lock support), it still cannot open a notebook the first copy has open.
 */
class SingleInstance(private val home: File) {
    enum class Outcome {
        /** This process is the single instance. */
        Owner,
        /** Another process already is. */
        Other,
        /** The lock could not be used (read-only folder, no lock support): run as before. */
        Unknown,
    }

    /** What a second copy asked for: open [paths] (may be empty: just bring the window forward). */
    class Request(val paths: List<File>)

    private val inbox get() = File(home, "inbox")
    private var channel: FileChannel? = null
    private var lock: FileLock? = null

    fun acquire(): Outcome = try {
        home.mkdirs()
        val ch = FileChannel.open(File(home, "instance.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val l = try { ch.tryLock() } catch (_: OverlappingFileLockException) { null }
        if (l == null) {
            ch.close()
            Outcome.Other
        } else {
            channel = ch
            lock = l
            // Requests from before this start were meant for a copy that is gone.
            inbox.listFiles()?.forEach { it.delete() }
            Outcome.Owner
        }
    } catch (_: IOException) {
        Outcome.Unknown
    }

    /**
     * Asks the running copy to open [files] (or just come forward when empty). Returns true when
     * it took the request within [waitMs]; false means nobody did (the running copy is stuck) and
     * the request is withdrawn.
     */
    fun forward(files: List<File>, waitMs: Long = 0): Boolean {
        inbox.mkdirs()
        val name = "req-${System.nanoTime()}-${(Math.random() * 1e9).toLong()}"
        val tmp = File(inbox, "$name.tmp")
        val req = File(inbox, "$name.req")
        tmp.writeText(files.joinToString("\n") { it.absolutePath }, Charsets.UTF_8)
        Files.move(tmp.toPath(), req.toPath(), StandardCopyOption.ATOMIC_MOVE)
        val end = System.currentTimeMillis() + waitMs
        while (req.exists() && System.currentTimeMillis() < end) Thread.sleep(50)
        if (!req.exists()) return true
        if (waitMs > 0) req.delete()
        return waitMs == 0L
    }

    /**
     * Hands every request to [take], for as long as the caller runs. The system wakes this when a file arrives, so nothing runs in
     * between; where a folder cannot be watched (some network shares) it looks every two seconds.
     */
    suspend fun requests(take: suspend (Request) -> Unit) {
        inbox.mkdirs()
        val watch = runCatching { inbox.toPath().fileSystem.newWatchService().also { inbox.toPath().register(it, StandardWatchEventKinds.ENTRY_CREATE) } }.getOrNull()
        try {
            while (true) {
                for (r in withContext(Dispatchers.IO) { takeRequests() }) take(r)
                if (watch == null) delay(2000)
                else { runInterruptible(Dispatchers.IO) { watch.take().apply { pollEvents(); reset() } }; delay(20) }
            }
        } finally { runCatching { watch?.close() } }
    }

    /** The pending requests from second copies, oldest first. Each is returned once. Only existing supported files are kept. */
    fun takeRequests(): List<Request> {
        val files = inbox.listFiles { f -> f.name.endsWith(".req") }?.sortedBy { it.name } ?: return emptyList()
        val out = ArrayList<Request>()
        for (f in files) {
            val text = try { f.readText(Charsets.UTF_8) } catch (_: IOException) { continue }
            if (!f.delete()) continue
            out += Request(text.lines().filter { it.isNotBlank() }.map(::File).filter { it.isFile && it.extension.lowercase() in app.anotelly.core.storage.IncomingFile.extensions })
        }
        return out
    }
}

/**
 * One OS lock per open notebook, in `locks/` in the data folder. [acquire] returns null when
 * another process has the notebook open. Inside this process the same notebook can be leased
 * twice (closing one notebook while reopening it); the lock stays until the last lease closes.
 * If the lock file cannot be used at all, the notebook is allowed (we cannot tell).
 */
class NotebookLocks(private val home: File) {
    private class Held(val channel: FileChannel, val lock: FileLock, var leases: Int)
    private val held = HashMap<String, Held>()

    fun acquire(notebookId: String): AutoCloseable? = synchronized(held) {
        held[notebookId]?.let { it.leases++; return Lease(notebookId) }
        try {
            val dir = File(home, "locks").apply { mkdirs() }
            val ch = FileChannel.open(File(dir, fileName(notebookId)).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val l = try { ch.tryLock() } catch (_: OverlappingFileLockException) { null }
            if (l == null) { ch.close(); return null }
            held[notebookId] = Held(ch, l, 1)
        } catch (_: IOException) {
            return NoLease
        }
        Lease(notebookId)
    }

    private inner class Lease(private val id: String) : AutoCloseable {
        private var closed = false
        override fun close() { synchronized(held) { closeLocked() } }
        private fun closeLocked() {
            if (closed) return
            closed = true
            val h = held[id] ?: return
            if (--h.leases == 0) {
                held.remove(id)
                runCatching { h.lock.release() }
                runCatching { h.channel.close() }
            }
        }
    }

    private object NoLease : AutoCloseable { override fun close() {} }

    private fun fileName(id: String): String {
        val safe = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(80)
        return "$safe-${Integer.toHexString(id.hashCode())}.lock"
    }
}
