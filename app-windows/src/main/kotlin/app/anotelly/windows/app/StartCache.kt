package app.anotelly.windows.app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.Density
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.PlatformActions
import app.anotelly.core.ui.SampleNotebook
import app.anotelly.core.ui.Screen
import app.anotelly.windows.input.InputLog
import app.anotelly.windows.input.PenInputService
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.DWORD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.swing.Swing
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/**
 * Java can keep the app's classes ready to use in a file, which makes the start two to three times faster and the app smaller in memory
 * (docs/features/light-quiet-fast.md). The file only fits the very files it was made from, so every PC makes its own: once per version,
 * well after the start, on mains power, at the lowest priority and without a window. Without it the app just starts as before.
 */
object StartCache {
    const val ARG = "--make-start-cache"
    private const val WAIT_MS = 90_000L

    /** The installed app's program file; null when it runs from a build folder. */
    private val program: File? get() = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile }

    /** Where the cache is ([dir] is the program's `app` folder); the installer's options name the same file. */
    class Files(dir: File) { val cache = File(dir, "start.aot"); val made = File(dir, "start.version"); val notes = File(dir, "start.record") }

    fun files(program: File) = Files(File(program.parentFile, "app"))

    /** The launcher that does not use the cache, made by the build. */
    private fun helper(program: File) = File(program.parentFile, "AnotellyPrepare.exe")

    /** One try per version: a PC where it cannot be made is not asked again and again. */
    fun wanted(f: Files, version: String): Boolean = f.cache.parentFile.canWrite() && (runCatching { f.made.readText() }.getOrNull() != version)

    fun later(scope: CoroutineScope, version: String, onBattery: () -> Boolean) {
        val exe = program ?: return
        scope.launch(Dispatchers.IO) {
            delay(WAIT_MS)
            val f = files(exe)
            if (!helper(exe).isFile || !wanted(f, version) || onBattery()) return@launch
            runCatching { runInterruptible { f.made.writeText(version); make(helper(exe), f) } }.onSuccess { InputLog.log("start cache: ${f.cache.length() / 1_000_000} MB") }.onFailure { InputLog.log("no start cache: $it") }
        }
    }

    /** First a hidden run notes which classes are used, then Java writes the cache from the notes. */
    internal fun make(exe: File, f: Files) {
        f.cache.delete()
        try {
            step(exe, "-XX:AOTMode=record -XX:AOTConfiguration=\"${f.notes}\"")
            check(f.notes.isFile) { "nothing was recorded" }
            step(exe, "-XX:AOTMode=create -XX:AOTConfiguration=\"${f.notes}\" -XX:AOTCache=\"${f.cache}\"")
        } finally { f.notes.delete() }
        check(f.cache.isFile) { "nothing was written" }
    }

    private fun step(exe: File, options: String) {
        val p = ProcessBuilder(exe.path, ARG).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).apply { environment()["JAVA_TOOL_OPTIONS"] = options }.start()
        runCatching { Kernel32.INSTANCE.OpenProcess(0x0200, false, p.pid().toInt())?.let { h -> Kernel32.INSTANCE.SetPriorityClass(h, DWORD(0x40)); Kernel32.INSTANCE.CloseHandle(h) } }
        if (!p.waitFor(3, TimeUnit.MINUTES)) { p.destroyForcibly(); error("took too long") }
    }

    /** The hidden run: the library, the sample notebook and the menus, drawn into memory with notes that exist only there. */
    fun rehearse() {
        val io = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing); val store = JvmStore.open(null) { System.currentTimeMillis() }
        var t = 1_000_000_000L
        fun <T> ui(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
        lateinit var app: AppState; lateinit var scene: ImageComposeScene
        fun frames(n: Int) = repeat(n) { ui { t += 16_000_000L; scene.render(t).close() }; Thread.sleep(4) }
        fun until(ok: () -> Boolean) { var n = 0; while (n++ < 400 && !ui(ok)) frames(1) }
        try {
            // The real window's classes, without ever showing one.
            runCatching { ui { ComposeWindow().run { setSize(400, 300); setContent { }; pack(); dispose() } } }
            ui {
                app = AppState(store, io, scope, { System.currentTimeMillis() }, pointerName = "Mouse", pointerDrawsDefault = true)
                scope.launch { app.settings.load(); app.settings.markDeskTipsSeen() }
                scene = ImageComposeScene(1360, 900, Density(1f), Dispatchers.Swing) { WindowsRoot(app, WindowsSettings(app), PenInputService(), PlatformActions(), { null }) }
            }
            until { app.screen == Screen.Library && app.library.loaded }; frames(20)
            var id: String? = null
            ui { scope.launch { id = app.onStore { SampleNotebook.create(this, null) }; app.openNotebook(id!!) } }
            until { app.editor != null }; frames(30)
            for (menu in listOf("pen", "insert", "eraser", "lasso", "shape", "text")) { ui { app.shell.popover = menu }; frames(6) }
            ui { app.shell.popover = null; app.shell.moreOpen = true }; frames(6)
            ui { app.shell.closeMenus(); app.editor?.viewport?.pan(0f, -300f) }; frames(20)
            ui { app.closeNotebook() }; until { app.screen == Screen.Library }; frames(10)
            ui { app.openSettings() }; frames(10); ui { scene.close() }
        } finally { scope.cancel(); io.close() }
    }
}
