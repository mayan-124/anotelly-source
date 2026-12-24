package app.anotelly.windows

import app.anotelly.core.storage.JvmLineHttp
import app.anotelly.core.storage.LineHttp
import app.anotelly.core.ui.ai.*
import app.anotelly.windows.app.WindowsSecrets
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import kotlin.test.*

/** The real parts under the AI helper: Windows' own sealing, and streaming over a real connection to a server on this PC. */
class WindowsServicesTest {
    @Test fun aKeyIsSealedByWindowsAndOpensAgain() {
        val key = "sk-test-é-123".encodeToByteArray(); val sealed = WindowsSecrets.seal(key)
        assertFalse(sealed.decodeToString().contains("sk-test")); assertContentEquals(key, WindowsSecrets.open(sealed)); assertNull(WindowsSecrets.open(sealed.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })); assertNull(WindowsSecrets.open(byteArrayOf(1, 2, 3)))
    }

    private fun served(answer: (com.sun.net.httpserver.HttpExchange) -> Unit, block: suspend (Int) -> Unit) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }; s.createContext("/", answer); s.start()
        try { runBlocking { block(s.address.port) } } finally { s.stop(0) }
    }

    @Test fun anAnswerStreamsInPieceByPiece() {
        var auth: String? = null
        served({ x -> auth = x.requestHeaders.getFirst("Authorization"); x.requestBody.readBytes(); x.sendResponseHeaders(200, 0); x.responseBody.use { o -> for (w in listOf("Plants ", "make ", "sugar é.")) { o.write("data: {\"choices\":[{\"delta\":{\"content\":\"$w\"}}]}\n\n".encodeToByteArray()); o.flush(); Thread.sleep(80) }; o.write("data: [DONE]\n\n".encodeToByteArray()) } }) { port ->
            val at = ArrayList<Long>(); val out = StringBuilder(); AiClient(JvmLineHttp()).ask(AiAccount(AiService.Other, "m", "http://127.0.0.1:$port/v1"), "k1", "", listOf(AiTurn(true, "Hi"))) { at += System.nanoTime(); out.append(it) }
            assertEquals("Plants make sugar é.", out.toString()); assertEquals("Bearer k1", auth); assertTrue((at.last() - at.first()) / 1e6 > 90, "words come as they are written, not all at the end")
        }
    }

    @Test fun errorsRedirectsAndCancelling() {
        served({ x -> x.sendResponseHeaders(401, 0); x.responseBody.use { it.write("{\"error\":{\"message\":\"bad\"}}".encodeToByteArray()) } }) { port -> assertEquals(401, assertFailsWith<LineHttp.Failed> { JvmLineHttp().lines("http://127.0.0.1:$port/", emptyMap(), "{}") {} }.status) }
        var followed = false
        served({ x -> if (x.requestURI.path == "/two") followed = true; x.responseHeaders.add("Location", "/two"); x.sendResponseHeaders(302, -1); x.close() }) { port -> assertFailsWith<LineHttp.Failed> { JvmLineHttp().lines("http://127.0.0.1:$port/one", mapOf("Authorization" to "k"), null) {} } }
        assertFalse(followed, "a key never follows to another address")
        served({ x -> x.sendResponseHeaders(200, 0); x.responseBody.write("data: 1\n".encodeToByteArray()); x.responseBody.flush(); Thread.sleep(8000); runCatching { x.close() } }) { port ->
            val t = System.nanoTime(); val got = CompletableDeferred<Unit>(); val j = CoroutineScope(Dispatchers.Default).launch { JvmLineHttp().lines("http://127.0.0.1:$port/", emptyMap(), null) { got.complete(Unit) } }
            withTimeout(5000) { got.await() }; j.cancelAndJoin(); assertTrue((System.nanoTime() - t) / 1e9 < 4, "stopping does not wait for the server")
        }
    }
}
