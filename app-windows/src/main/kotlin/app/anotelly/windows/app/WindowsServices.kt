package app.anotelly.windows.app

import app.anotelly.core.storage.SecretBox
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.net.URI

/** Secrets sealed by Windows itself (DPAPI): only this Windows account on this PC can open them. */
object WindowsSecrets : SecretBox {
    private val also = "Anotelly".encodeToByteArray()
    override fun seal(data: ByteArray): ByteArray = Crypt32Util.cryptProtectData(data, also, 1 /* no question to the user */, "Anotelly", null)
    override fun open(data: ByteArray): ByteArray? = runCatching { Crypt32Util.cryptUnprotectData(data, also, 1, null) }.getOrNull()
}

/** Opens a site beside the app: Edge as a narrow window without tabs when it is there, otherwise the default browser. */
object SideBrowser {
    private val edge: File? = listOf("ProgramFiles(x86)", "ProgramFiles").mapNotNull(System::getenv).map { File(it, "Microsoft/Edge/Application/msedge.exe") }.firstOrNull { it.isFile }
    fun open(url: String, area: java.awt.Rectangle?) {
        val u = app.anotelly.core.ui.WebState.safe(url)?.let { runCatching { URI(it).toASCIIString() }.getOrNull() } ?: return
        val e = edge
        // The address is one argument of a program started directly, never a line for a shell.
        if (e != null && runCatching { ProcessBuilder(buildList { add(e.path); add("--app=$u"); area?.let { add("--window-size=${it.width},${it.height}"); add("--window-position=${it.x},${it.y}") } }).start() }.isSuccess) return
        runCatching { java.awt.Desktop.getDesktop().browse(URI(u)) }
    }
    /** The right part of the screen [window] is on. */
    fun beside(window: java.awt.Window?): java.awt.Rectangle? {
        val g = window?.graphicsConfiguration ?: return null; val b = g.bounds; val i = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(g); val w = (b.width * 0.36).toInt().coerceIn(420, 720)
        return java.awt.Rectangle(b.x + b.width - i.right - w, b.y + i.top, w, b.height - i.top - i.bottom)
    }
}
