package app.anotelly.windows.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import app.anotelly.core.ui.AtlasFiles
import app.anotelly.core.ui.AtlasState
import app.anotelly.core.ui.WebPage
import app.anotelly.core.ui.WebState
import app.anotelly.windows.input.InputLog
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.W32APIOptions
import java.awt.Canvas
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Microsoft's WebView2 (the engine of Edge, already part of Windows 11) for the web panel (docs/features/web-panel.md). It has a thread of
 * its own with its own message loop: a slow site never holds up the app's window or the pen. Sites keep their cookies in [folder] only.
 */
class WindowsBrowser private constructor(private val loader: Loader, private val folder: File, val version: String) {
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()
    @Volatile private var id = 0
    private val started = CountDownLatch(1)
    /** The browser process shared by all views; only touched on the browser's thread. */
    private var environment: Com? = null
    private val waiting = ArrayList<(Com?) -> Unit>()
    private var starting: ComHandler? = null
    private val open = ArrayList<View>()

    init {
        thread(name = "anotelly-web", isDaemon = true) {
            Ole.I.CoInitializeEx(null, 2 /* one thread with a message loop */)
            val m = Memory(64); Win.I.PeekMessageW(m, null, 0, 0, 0); id = Kernel32.INSTANCE.GetCurrentThreadId(); started.countDown()
            while (Win.I.GetMessageW(m, null, 0, 0) > 0) {
                if (m.getPointer(0) == null && m.getInt(8) == WAKE) Unit else { Win.I.TranslateMessage(m); Win.I.DispatchMessageW(m) }
                while (true) { val t = tasks.poll() ?: break; runCatching(t).onFailure { InputLog.log("web panel: $it") } }
            }
        }
        started.await(5, TimeUnit.SECONDS)
    }

    internal fun post(task: () -> Unit) { tasks += task; Win.I.PostThreadMessageW(id, WAKE, null, null) }

    private fun withEnvironment(then: (Com?) -> Unit) {
        environment?.let { then(it); return }
        waiting += then
        if (waiting.size > 1) return
        folder.mkdirs()
        val h = ComHandler("4e8a3389-c9d8-4bd2-b6b5-124fee6cc14d") { error, env ->
            environment = env?.let(::Com)?.also { it.call(1) }
            if (env == null) InputLog.log("web panel: WebView2 did not start, 0x${Pointer.nativeValue(error ?: Pointer.NULL).toString(16)}")
            val all = waiting.toList(); waiting.clear(); all.forEach { it(environment) }
        }
        starting = h
        val r = loader.CreateCoreWebView2EnvironmentWithOptions(null, WString(folder.path), null, h.at)
        if (r < 0) { InputLog.log("web panel: WebView2 cannot start, 0x${r.toUInt().toString(16)}"); val all = waiting.toList(); waiting.clear(); all.forEach { it(null) } }
    }

    /** One browser in one window. Made and used on the browser's thread; what it finds out is told on the UI thread. */
    internal inner class View(private val parent: Long, private val web: WebState, private val page: WebPage, /** Set: this view shows the 3D atlas and nothing else. */ private val atlas: AtlasState?, private val failed: () -> Unit) {
        private var host: Pointer? = null; private var controller: Com? = null; private var core: Com? = null; private var wanted: String? = null; @Volatile private var closed = false
        private val keep = ArrayList<ComHandler>()

        fun start(url: String?) {
            wanted = url
            withEnvironment { env ->
                if (closed) return@withEnvironment
                if (env == null) { SwingUtilities.invokeLater(failed); return@withEnvironment }
                val (w, h) = size(); val box = Win.I.CreateWindowExW(0, WString("STATIC"), null, CHILD, 0, 0, w, h, Pointer(parent), null, null, null) ?: run { SwingUtilities.invokeLater(failed); return@withEnvironment }
                host = box
                val made = ComHandler("6c4819f3-c9b7-4260-8127-c9f5bde7f68c") { _, c -> if (c == null) SwingUtilities.invokeLater(failed) else ready(Com(c).also { it.call(1) }) }
                keep += made
                if (env.call(3, box, made.at) < 0) SwingUtilities.invokeLater(failed)
            }
        }

        private fun ready(c: Com) {
            if (closed) { c.call(24); c.release(); return }
            controller = c; val v = c.object_(25) ?: return SwingUtilities.invokeLater(failed); core = v
            // Sites get a browser, nothing of the app: no developer tools, no messages to us, no objects of ours.
            v.object_(3)?.let { s -> s.call(6, if (atlas == null) 0 else 1); if (atlas != null) { s.call(14, 0); s.call(18, 0) }; s.call(10, 0); s.call(12, 0); s.call(16, 0); s.release() }
            fun hear(add: Int, iid: String, run: (Pointer?, Pointer?) -> Unit) { val h = ComHandler(iid, run); keep += h; v.call(add, h.at, Memory(8)) }
            if (atlas != null) { own(atlas, v, ::hear); fit(); c.call(4, 1); v.call(5, WString(AtlasFiles.HOME)); return }
            hear(7, "9adbe429-f36d-432b-9ddc-f8881fbd76e3") { _, a -> val e = Com(a!!); val u = e.text(3).orEmpty(); if (WebState.safe(u) == null && !u.startsWith("about:")) e.call(8, 1) else tell(loading = true) }
            hear(11, "3c067f9f-5388-4772-8b48-79f7ef1ab37c") { _, _ -> tell() }
            hear(13, "c79a420c-efd9-4058-9295-3e8b4bcab645") { _, _ -> tell() }
            hear(46, "f5f2b923-953e-4042-9f95-f3a118e1afd4") { _, _ -> tell() }
            hear(15, "d33a35bf-1c49-4f98-93ab-006e0533fe1c") { _, _ -> tell(loading = false, visited = true) }
            // A link for a new window opens here. Real small windows (a sign-in) stay windows: they answer to the page that opened them.
            hear(44, "d4c185fe-c81c-4989-97af-2d3fa7ab5651") { _, a -> val e = Com(a!!); val f = e.object_(10); val small = f?.flag(4) == true; f?.release(); val u = e.text(3).orEmpty(); if (!small || WebState.safe(u) == null) { e.call(6, 1); WebState.safe(u)?.let(::go) } }
            fit(); c.call(4, 1); wanted?.let(::go)
        }

        /** The atlas: its files come out of the app, no other address opens, and it may send the app messages. */
        private fun own(atlas: AtlasState, v: Com, hear: (Int, String, (Pointer?, Pointer?) -> Unit) -> Unit) {
            v.call(57, WString("*"), 0)
            hear(55, "ab00b74c-15f1-4646-80e8-e76341d25d71") { _, a ->
                val e = Com(a!!); val r = e.object_(3) ?: return@hear; val url = r.text(3).orEmpty(); r.release(); val b = AtlasFiles.read(url); val s = Shlwapi.I.SHCreateMemStream(b ?: ByteArray(1), b?.size ?: 0); val out = PointerByReference()
                val head = "Content-Type: ${AtlasFiles.mime(url.substringBefore('?'))}\r\nCache-Control: no-store"
                if (environment?.call(4, s, if (b == null) 404 else 200, WString(if (b == null) "Not Found" else "OK"), WString(head), out)?.let { it >= 0 } == true) out.value?.let(::Com)?.let { e.call(5, it.at); it.release() }
                s?.let { Com(it).release() }
            }
            hear(7, "9adbe429-f36d-432b-9ddc-f8881fbd76e3") { _, a -> val e = Com(a!!); if (e.text(3)?.startsWith(AtlasFiles.HOME) != true) e.call(8, 1) }
            hear(44, "d4c185fe-c81c-4989-97af-2d3fa7ab5651") { _, a -> Com(a!!).call(6, 1) }
            hear(34, "57213f19-00e6-49fa-8e07-898ea01ecbd2") { _, a -> val e = Com(a!!); if (e.text(3)?.startsWith(AtlasFiles.ORIGIN + "/") == true) e.text(5)?.let { t -> SwingUtilities.invokeLater { if (!closed) atlas.hear(t) } } }
            // The drawing process can end (a driver update, too little memory): the panel says so; opened again it goes on where it was.
            hear(25, "79e0aea4-990b-42d9-aa1d-0fcc2e5bc7f1") { _, _ -> SwingUtilities.invokeLater { if (!closed) atlas.failed = true } }
        }

        private fun size(): Pair<Int, Int> { val r = Memory(16); Win.I.GetClientRect(Pointer(parent), r); return maxOf(1, r.getInt(8)) to maxOf(1, r.getInt(12)) }
        fun fit() { val (w, h) = size(); host?.let { Win.I.MoveWindow(it, 0, 0, w, h, true) }; controller?.call(6, Memory(16).apply { setInt(0, 0); setInt(4, 0); setInt(8, w); setInt(12, h) }) }
        fun go(url: String) { val u = WebState.safe(url) ?: return; wanted = u; core?.let { if (it.text(4) != u) it.call(5, WString(u)) } }
        fun back() { core?.call(40) }
        fun forward() { core?.call(41) }
        fun reload() { core?.call(31) }
        /** For tests: what the page answers to [script], or null. */
        internal fun run(script: String, answer: (String?) -> Unit) { val h = ComHandler("49511172-cc67-4bca-9923-137112f4c4cc") { _, s -> answer(s?.getWideString(0)) }; keep += h; if (core?.call(29, WString(script), h.at)?.let { it < 0 } != false) answer(null) }

        private fun tell(loading: Boolean? = null, visited: Boolean = false) {
            val v = core ?: return; val url = v.text(4).orEmpty(); val title = v.text(48).orEmpty(); val back = v.flag(38); val on = v.flag(39)
            SwingUtilities.invokeLater {
                if (page.url == null) return@invokeLater
                page.canBack = back; page.canForward = on; page.title = title; if (loading != null) page.loading = loading
                if (WebState.safe(url) != null) { page.url = url; if (visited) web.visited(url, title) }
            }
        }

        fun close() { if (closed) return; closed = true; core?.release(); core = null; controller?.let { it.call(24); it.release() }; controller = null; host?.let { Win.I.DestroyWindow(it) }; host = null; open -= this }
        fun forget(done: (Boolean) -> Unit) {
            val all = core?.ask("f75f09a8-667e-4983-88d6-c8773f315e84"); val p = all?.object_(105); val p2 = p?.ask("fa740d4b-5eae-4344-a8ad-74be31925397")
            val h = ComHandler("e9710a06-1d1d-49b2-8234-226f35846ae5") { e, _ -> done(e == null || Pointer.nativeValue(e) and 0x80000000 == 0L) }; keep += h
            if (p2 == null || p2.call(12, h.at) < 0) done(false)
            p2?.release(); p?.release(); all?.release()
        }
    }

    internal fun view(parent: Long, web: WebState, page: WebPage, atlas: AtlasState? = null, failed: () -> Unit) = View(parent, web, page, atlas, failed).also { v -> post { open += v } }

    /** Deletes cookies, sign-ins and stored pages: by the open browser, or by removing its folder when none is open. */
    fun forget() = post { val v = open.lastOrNull(); if (v != null) v.forget {} else { environment?.release(); environment = null; thread(isDaemon = true) { repeat(20) { if (!folder.exists() || folder.deleteRecursively()) return@thread; Thread.sleep(250) } } } }

    companion object {
        private const val WAKE = 0x8001; private const val CHILD = 0x40000000 or 0x10000000 or 0x02000000

        /** Null when this PC has no WebView2 runtime; sites then open beside the app. [home]: the app's data folder. */
        fun open(home: File): WindowsBrowser? = runCatching {
            val bytes = WindowsBrowser::class.java.getResourceAsStream("/webview2/WebView2Loader.dll")?.use { it.readBytes() } ?: return null
            val dll = File(home, "web-loader/WebView2Loader.dll")
            // Always the file that came with the app, never one somebody else put there.
            if (!dll.isFile || !dll.readBytes().contentEquals(bytes)) { dll.parentFile.mkdirs(); dll.writeBytes(bytes) }
            val loader = Native.load(dll.path, Loader::class.java, W32APIOptions.UNICODE_OPTIONS)
            val v = PointerByReference(); if (loader.GetAvailableCoreWebView2BrowserVersionString(null, v) < 0 || v.value == null) return null
            WindowsBrowser(loader, File(home, "web"), v.value.getWideString(0).also { Ole.I.CoTaskMemFree(v.value) })
        }.onFailure { InputLog.log("web panel: no WebView2: $it") }.getOrNull()
    }
}

/** The part of the window the browser draws in. */
internal class BrowserCanvas(private val browser: WindowsBrowser, private val web: WebState, private val page: WebPage, private val atlas: AtlasState? = null, private val failed: () -> Unit) : Canvas() {
    internal var view: WindowsBrowser.View? = null
    init { addComponentListener(object : ComponentAdapter() { override fun componentResized(e: ComponentEvent) { view?.let { v -> browser.post { v.fit() } } } }) }
    override fun addNotify() {
        super.addNotify()
        val v = browser.view(Native.getComponentID(this), web, page, atlas, failed); view = v; if (atlas != null) atlas.run = { s -> browser.post { v.run(s) {} } }; val url = page.url; browser.post { v.start(url) }
        page.back = { browser.post(v::back) }; page.forward = { browser.post(v::forward) }; page.reload = { browser.post(v::reload) }
    }
    fun show(url: String) { view?.let { v -> browser.post { v.go(url) } } }
    override fun removeNotify() {
        // Its own window goes first; otherwise Windows would tear it down from another thread.
        val v = view; view = null; page.back = {}; page.forward = {}; page.reload = {}; page.loading = false; atlas?.gone()
        if (v != null) { val done = CountDownLatch(1); browser.post { try { v.close() } finally { done.countDown() } }; done.await(1500, TimeUnit.MILLISECONDS) }
        super.removeNotify()
    }
}

@Composable
fun BrowserPanel(browser: WindowsBrowser, web: WebState, page: WebPage, modifier: Modifier) {
    val canvas = remember { BrowserCanvas(browser, web, page) { val u = page.url; web.browser = null; page.url = null; if (u != null) web.open(u) } }
    SwingPanel(factory = { canvas }, modifier = modifier)
    LaunchedEffect(page.url) { page.url?.let(canvas::show) }
}

/** The 3D atlas in a browser of its own that knows no address but the atlas (docs/features/atlas-3d.md). */
@Composable
fun AtlasView(browser: WindowsBrowser, web: WebState, atlas: AtlasState, modifier: Modifier) {
    val canvas = remember { BrowserCanvas(browser, web, WebPage(), atlas) { atlas.failed = true } }
    SwingPanel(factory = { canvas }, modifier = modifier)
}
