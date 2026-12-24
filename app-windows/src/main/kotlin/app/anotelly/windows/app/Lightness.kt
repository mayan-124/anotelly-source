package app.anotelly.windows.app

import app.anotelly.core.ui.StartSwitch
import com.sun.jna.Function
import com.sun.jna.platform.win32.Kernel32
import java.io.File

/** What Windows itself can do for a light app (docs/features/light-quiet-fast.md). */
object Lightness {
    /**
     * Drawing without the graphics card: its driver alone takes about 90 MB of the app's memory. Chosen before the first window exists,
     * so the choice is a small file beside the notes, not a row in the database.
     */
    fun drawing(home: File): StartSwitch {
        val f = File(home, "light-drawing")
        return StartSwitch({ f.isFile }) { on -> runCatching { if (on) { home.mkdirs(); f.writeText("1") } else f.delete() } }
    }

    /** Call before any window is made. A choice made from outside (SKIKO_RENDER_API, -Dskiko.renderApi) stays. */
    fun applyDrawing(home: File) {
        if (drawing(home).on() && System.getProperty(RENDER) == null && System.getenv("SKIKO_RENDER_API") == null) System.setProperty(RENDER, "SOFTWARE_FAST")
    }

    /** Minimised: Windows may use this memory for other programs; what is needed again comes back by itself. */
    fun handBack(): Boolean = runCatching {
        Function.getFunction("kernel32", "K32EmptyWorkingSet").invokeInt(arrayOf(Kernel32.INSTANCE.GetCurrentProcess())) != 0
    }.getOrDefault(false)

    internal const val RENDER = "skiko.renderApi"
}
