package app.anotelly.core.storage

import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [LineHttp] on the platform's own connection. Reading blocks for as long as the server is silent, and so does closing the connection from
 * outside; so it runs on a thread of its own, and cancelling leaves at once while that thread closes up when it can.
 */
class JvmLineHttp : LineHttp {
    override suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit): Unit = suspendCancellableCoroutine { go ->
        val left = AtomicBoolean(false)
        thread(name = "anotelly-http", isDaemon = true) {
            val c = try { URI(url).toURL().openConnection() as HttpURLConnection } catch (e: Exception) { go.resumeWithException(IOException("no such address", e)); return@thread }
            go.invokeOnCancellation { left.set(true); thread(isDaemon = true) { runCatching { c.disconnect() } } }
            val end = runCatching { read(c, headers, body) { if (left.get()) throw IOException("stopped"); onLine(it) } }
            runCatching { c.disconnect() }
            if (!left.get()) end.fold({ go.resume(Unit) }, { go.resumeWithException(it) })
        }
    }

    private fun read(c: HttpURLConnection, headers: Map<String, String>, body: String?, onLine: (String) -> Unit) {
        // A key must not follow to another address.
        c.instanceFollowRedirects = false; c.connectTimeout = 15_000; c.readTimeout = 180_000
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.encodeToByteArray()) } }
        val status = c.responseCode
        if (status !in 200..299) throw LineHttp.Failed(status, runCatching { c.errorStream?.use { it.start(20_000).decodeToString() } }.getOrNull().orEmpty())
        c.inputStream.bufferedReader().useLines { l -> for (line in l) onLine(line) }
    }

    private fun InputStream.start(n: Int): ByteArray { val out = ByteArrayOutputStream(); val b = ByteArray(4096); while (out.size() < n) { val k = read(b); if (k < 0) break; out.write(b, 0, k) }; return out.toByteArray() }
}
