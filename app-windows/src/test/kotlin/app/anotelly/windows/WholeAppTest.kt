package app.anotelly.windows

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import app.anotelly.core.ink.PointerKind
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.windows.app.WindowsRoot
import app.anotelly.windows.app.WindowsSettings
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenInputService
import app.anotelly.windows.input.PenPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import kotlin.math.sin
import kotlin.test.*

/** The complete Windows app, drawn without a window: what it costs, and that it rests when nothing happens. */
class WholeAppTest {
    /** Runs [f] on the window thread. Should that thread ever stand still, the test says where instead of waiting for ever. */
    private fun <T> ui(f: () -> T): T {
        var r: Result<T>? = null; val done = java.util.concurrent.CountDownLatch(1); SwingUtilities.invokeLater { r = runCatching(f); done.countDown() }
        if (!done.await(60, java.util.concurrent.TimeUnit.SECONDS)) fail("the window thread stands still:\n" + Thread.getAllStackTraces().filter { (t, s) -> s.isNotEmpty() && !t.isDaemon || t.name.startsWith("AWT") }.entries.joinToString("\n") { (t, s) -> t.name + "\n  " + s.take(25).joinToString("\n  ") })
        return r!!.getOrThrow()
    }
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    private val store = JvmStore.open(null) { System.currentTimeMillis() }
    private lateinit var app: AppState; private lateinit var pen: PenInputService; private lateinit var scene: ImageComposeScene; private var t = 1_000_000_000L

    private fun line(id: String, i: Int) = Stroke(id, BrushSpec(BrushIds.FOUNTAIN, 0xFF1E3A8A.toInt(), 1.6f), StrokePoints.Builder().apply { val x = 20f + i % 8 * 68f; val y = 16f + i / 8 % 50 * 16f; for (k in 0..40) add(x + k * 1.5f, y + 6f * sin(k / 3f), .3f + .6f * sin(k / 40f * 3.14f), .3f, .5f, k * 6) }.build())
    private fun start(width: Int = 1440, height: Int = 900) { ui { app = AppState(store, io, scope, { System.currentTimeMillis() }, pointerName = "Mouse", pointerDrawsDefault = true); pen = PenInputService(createBackend = { error("no pen in a test") }) }
        ui { runBlocking { } ; scope.launch { app.settings.load(); app.settings.markDeskTipsSeen() } }; Thread.sleep(200)
        ui { val win = WindowsSettings(app); scene = ImageComposeScene(width, height, Density(1f), Dispatchers.Swing) { WindowsRoot(app, win, pen, PlatformActions(), { null }) } } }
    /** One frame, 8 ms of the app's time later; its cost in ms. */
    private fun frame(): Double = ui { t += 8_000_000L; val a = System.nanoTime(); scene.render(t).close(); (System.nanoTime() - a) / 1e6 }
    /** Draws until nothing asks for a frame any more; how many frames that took, or null when it never rests. */
    private fun rest(most: Int = 900): Int? { var quiet = 0; for (n in 0 until most) { if (ui { scene.hasInvalidations() }) { frame(); quiet = 0 } else { if (++quiet > 25) return n - 25; t += 8_000_000L; Thread.sleep(8) } }; return null }
    private fun until(what: String, ok: () -> Boolean) { repeat(600) { if (ui(ok)) return; frame(); Thread.sleep(3) }; fail(what) }
    private fun List<Double>.say() = sorted().let { "median %.1f, p95 %.1f, worst %.1f ms".format(it[it.size / 2], it[(it.size * .95).toInt()], it.last()) }
    private fun note(s: String) = println("PERF $s")
    /** What is really kept, after a clean-up, and what Java holds of the PC's memory; MB. */
    private fun memory(where: String): Double {
        repeat(3) { System.gc(); Thread.sleep(60) }
        val r = Runtime.getRuntime(); val live = (r.totalMemory() - r.freeMemory()) / 1048576.0
        val all = (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).committedVirtualMemorySize / 1048576.0
        note("memory, $where: %.0f MB kept, heap %.0f MB, process %.0f MB".format(live, r.totalMemory() / 1048576.0, all)); return live
    }

    @AfterTest fun end() { runCatching { ui { scene.close() } }; scope.cancel(); io.close() }

    @Test fun theLibraryRests() {
        runBlocking { repeat(24) { store.createNotebook("Notebook $it") } }; start(); until("library") { app.screen == Screen.Library && app.library.loaded }; frame(); note("first library drawn: %d ms after Java began".format(java.lang.management.ManagementFactory.getRuntimeMXBean().uptime))
        val n = rest(); note("library: at rest after $n frames"); assertNotNull(n, "the library asks for frames without end"); memory("library")
    }

    @Test fun aFullNotebookRestsAndAnswersThePen() {
        val id = runBlocking { val id = store.createNotebook("Dense", pageCount = 12); id }; start(); ui { scope.launch { app.openNotebook(id) } }; until("notebook") { app.editor != null }
        val e = ui { app.editor!! }; ui { e.performWithoutUndo(e.pages.flatMapIndexed { p, page -> List(400) { Operation.AddStroke(page.id, line("p$p-$it", it)) } }) }
        val n = rest(); note("full notebook: at rest after $n frames"); assertNotNull(n, "the open notebook asks for frames without end"); 
        // Budgets (docs/features/light-quiet-fast.md), with room for the other tests running in the same Java.
        assertTrue(memory("full notebook, just opened") < 110, "a full notebook is light")
        // Scrolling, from page to page.
        val scroll = ArrayList<Double>(); repeat(160) { ui { e.viewport.pan(0f, -14f) }; scroll += frame() }; note("scrolling a full notebook: ${scroll.say()}"); assertNotNull(rest())
        // Writing: the pen wakes the sleeping canvas, and its line is on the page.
        val had = ui { e.pages.sumOf { e.strokes(it.id).size } }; val write = ArrayList<Double>()
        for (k in 0 until 6) { for (i in 0..24) { pen.target!!(PenEvent(if (i == 0) PenPhase.Down else if (i == 24) PenPhase.Up else PenPhase.Move, PointerKind.Stylus, 500f + i * 6f, 420f + k * 14f, .5f)); Thread.sleep(2); if (ui { scene.hasInvalidations() }) write += frame() } }
        until("strokes arrive") { e.pages.sumOf { e.strokes(it.id).size } == had + 6 }; assertTrue(write.size > 60, "the canvas follows the pen: ${write.size} frames"); note("writing on a full page: ${write.say()}")
        val erase = ArrayList<Double>(); repeat(30) { ui { val p = e.pages[e.viewport.currentPage]; e.perform(listOf(Operation.EraseStroke(p.id, e.strokes(p.id)[60].id))) }; erase += frame() }; note("erasing on a full page: ${erase.say()}")
        val undo = ArrayList<Double>(); repeat(30) { ui { e.undo() }; undo += frame() }; note("undo on a full page: ${undo.say()}"); assertNotNull(rest(), "after writing it rests again")
        val zoom = ArrayList<Double>(); repeat(60) { k -> ui { e.viewport.zoomBy(if (k < 30) 1.02f else 1 / 1.02f, 700f, 450f) }; zoom += frame() }; note("zooming a full page: ${zoom.say()}"); assertNotNull(rest())
        ui { e.pagesOpen = true }; val open = List(12) { frame() }; note("opening the page overview: ${open.say()}"); assertNotNull(rest(), "the overview rests"); ui { e.requestRedraw() }; note("overview, one more frame: %.1f ms".format(frame()))
        assertTrue(ui { e.sketches.size } > 3, "thumbnails are made"); memory("full notebook, after work")
        ui { scope.launch { app.closeNotebook() } }; until("library") { app.screen == Screen.Library }; rest(); ui { app.restMemory() }; assertTrue(memory("back in the library") < 90, "a closed notebook is given back")
    }
}
