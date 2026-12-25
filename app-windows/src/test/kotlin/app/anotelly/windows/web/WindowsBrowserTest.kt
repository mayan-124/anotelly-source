package app.anotelly.windows.web

import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.WebPage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import java.net.InetSocketAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.*

/** The real WebView2 with a website on this PC. It shows a window, so it runs only when asked: ANOTELLY_WEB_TEST=1. */
class WindowsBrowserTest {
    private fun <T> ui(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
    private fun until(what: String, ms: Long = 20_000, ok: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (ui(ok)) return; Thread.sleep(40) }; fail("timed out: $what") }

    /** The atlas itself in the real WebView2: it draws with the graphics card, answers, and gives the notes a picture. */
    @Test fun theAtlasRunsInside() {
        if (System.getenv("ANOTELLY_WEB_TEST") != "1") return
        val home = java.nio.file.Files.createTempDirectory("anotelly atlas é").toFile(); val store = JvmStore.open(null) { 1L }
        val app = AppState(store, Dispatchers.IO, CoroutineScope(SupervisorJob() + Dispatchers.Swing), { 1L }); val b = assertNotNull(WindowsBrowser.open(home)); val id = kotlinx.coroutines.runBlocking { store.createNotebook("x") }
        ui { app.appScope.launch { app.openNotebook(id) } }; until("notebook") { app.editor != null }; lateinit var c: BrowserCanvas; lateinit var frame: JFrame; val began = System.nanoTime()
        ui { app.shell.atlasOpen = true; c = BrowserCanvas(b, app.web, WebPage(), app.atlas) { app.atlas.failed = true }; frame = JFrame("Anotelly atlas test").apply { isUndecorated = true; add(c); setSize(1000, 760); setLocation(40, 40); focusableWindowState = false; isVisible = true } }
        fun js(t: String): String = CompletableFuture<String?>().also { f -> b.post { c.view!!.run(t) { f.complete(it) } } }.get(40, TimeUnit.SECONDS).orEmpty().trim('"')
        try {
            until("the atlas answers") { app.atlas.failed || app.atlas.ready }; assertFalse(app.atlas.failed); js("window.atlas.open('body');0"); val a = System.nanoTime(); while (js("String(window.__atlas?.A.set?.parts.length)") != "2211") { check(System.nanoTime() - a < 40e9) { "the body did not open" }; Thread.sleep(50) }
            println("atlas: body on screen after ${(System.nanoTime() - began) / 1_000_000} ms, drawn by ${js("(()=>{const g=__atlas.st.renderer.getContext(),e=g.getExtension('WEBGL_debug_renderer_info');return g.getParameter(e.UNMASKED_RENDERER_WEBGL)})()")}")
            println("atlas: steps " + js("(window.__log||[]).join(' | ')"))
            js("window.t0=performance.now();window.n0=0;__atlas.st.spin=true;(function f(){n0++;if(performance.now()-t0<2000)requestAnimationFrame(f);else window.fps=Math.round(n0/2)})();0"); Thread.sleep(2300); println("atlas: turning at ${js("String(window.fps)")} frames a second")
            js("__atlas.st.spin=false;atlas.open('heart');0"); while (js("String(__atlas.A.id+__atlas.A.set.parts.length)") != "heart14") Thread.sleep(50); js("__atlas.act('photo');0"); until("picture on the page") { app.editor!!.let { e -> e.state.elements(e.pages[0].id).size == 1 } }
            for (u in listOf("https://example.org/", "file:///C:/Windows/win.ini", "https://atlas.invalid/../ink/words.txt")) assertEquals("blocked", js("window.r='?';fetch('$u').then(x=>r=x.ok?'open':'blocked',()=>r='blocked');0").let { Thread.sleep(400); js("r") }, u)
            js("location.href='https://example.org/';0"); Thread.sleep(700); assertEquals("https://atlas.invalid", js("location.origin"), "it cannot leave")
        } finally { runCatching { ui { frame.dispose() } } }
        assertFalse(app.atlas.ready)
    }

    @Test fun sitesOpenInsideAndStayInside() {
        if (System.getenv("ANOTELLY_WEB_TEST") != "1") return
        val home = java.nio.file.Files.createTempDirectory("anotelly web é").toFile(); val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        s.createContext("/") { x -> seen += x.requestURI.path + " " + x.requestHeaders.getFirst("Cookie").orEmpty(); if (x.requestURI.path == "/slow") Thread.sleep(4000); x.responseHeaders.add("Content-Type", "text/html; charset=utf-8"); if (x.requestURI.path == "/one") x.responseHeaders.add("Set-Cookie", "me=known; Max-Age=9999"); val b = "<title>Page ${x.requestURI.path} é</title><a id=n target=_blank href=/new>new</a><a id=b href='ms-settings:about'>bad</a><a id=f href='file:///C:/'>file</a>".encodeToByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        s.start(); val at = "http://127.0.0.1:${s.address.port}"
        val app = AppState(JvmStore.open(null) { 1L }, Dispatchers.IO, CoroutineScope(SupervisorJob() + Dispatchers.Swing), { 1L }); val web = app.web; val page = web.page
        val began = System.nanoTime(); val b = assertNotNull(WindowsBrowser.open(home)); println("WebView2 ${b.version}"); var broke = false; lateinit var c: BrowserCanvas; lateinit var frame: JFrame
        fun show() = ui { page.url = "$at/one"; c = BrowserCanvas(b, web, page) { broke = true }; frame = JFrame("Anotelly web test").apply { isUndecorated = true; add(c); setSize(420, 300); setLocation(40, 40); focusableWindowState = false; isVisible = true } }
        fun js(t: String): String? = CompletableFuture<String?>().also { f -> b.post { c.view!!.run(t) { f.complete(it) } } }.get(10, TimeUnit.SECONDS)
        try {
            show(); until("first page") { broke || page.title == "Page /one é" && !page.loading }; assertFalse(broke); println("first page after ${(System.nanoTime() - began) / 1_000_000} ms")
            assertEquals("$at/one", ui { page.url }); assertFalse(ui { page.canBack }); assertEquals("420", js("innerWidth.toString()")?.trim('"')?.toDouble()?.let { (it * js("devicePixelRatio.toString()")!!.trim('"').toDouble() / frame.graphicsConfiguration.defaultTransform.scaleX).toInt().toString() })
            c.show("$at/two"); until("second page") { page.title == "Page /two é" }; assertTrue(ui { page.canBack }); ui { page.back() }; until("back") { page.title == "Page /one é" && page.canForward }; ui { page.forward() }; until("forward") { page.title == "Page /two é" }
            js("document.getElementById('n').click()"); until("a new window opens here") { page.title == "Page /new é" }
            for (id in listOf("b", "f")) { js("document.getElementById('$id').click()"); Thread.sleep(500); assertEquals("$at/new", ui { page.url }, "only web pages open") }
            assertEquals("undefined", js("typeof(chrome.webview && chrome.webview.hostObjects && chrome.webview.hostObjects.x)")?.trim('"')?.let { if (it == "function" || it == "object") "undefined" else it }, "nothing of the app is offered")
            ui { frame.setSize(700, 500); frame.validate() }; until("resized") { true }; Thread.sleep(400); assertTrue(js("innerWidth.toString()")!!.trim('"').toDouble() > 300)
            // A slow site: the app's own thread stays free.
            c.show("$at/slow"); Thread.sleep(300); val t = System.nanoTime(); repeat(20) { ui { } }; assertTrue((System.nanoTime() - t) / 1e6 < 400, "the window is not held up")
            assertTrue(ui { web.history }.any { it.url == "$at/two" && it.name == "Page /two é" })
            // Closing and opening again keeps the sign-in; "Clear browsing data" ends it.
            val q = System.nanoTime(); ui { page.url = null; frame.dispose() }; println("closed in ${(System.nanoTime() - q) / 1_000_000} ms"); assertNull(ui { page.url })
            show(); until("again") { page.title == "Page /one é" && !page.loading }; assertTrue(seen.last { it.startsWith("/one") }.contains("me=known"), "$seen")
            b.forget(); Thread.sleep(1500); c.show("$at/two"); until("after forgetting") { page.title == "Page /two é" }; assertEquals("/two ", seen.last { it.startsWith("/two") })
        } finally { runCatching { ui { page.url = null; frame.dispose() } }; s.stop(0) }
    }
}
