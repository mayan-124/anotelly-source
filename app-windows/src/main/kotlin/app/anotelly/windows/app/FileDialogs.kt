package app.anotelly.windows.app

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/** Windows' own open and save dialogs (java.awt.FileDialog). Call on the Swing thread. */
class FileDialogs(private val parent: Frame) {
    /** Last folder used, so the next dialog starts there. */
    private var lastDir: String? = null

    /** Lets the user pick an existing file; [extensions] without dots, e.g. "pdf". */
    fun open(title: String, vararg extensions: String): File? {
        val d = FileDialog(parent, title, FileDialog.LOAD)
        lastDir?.let { d.directory = it }
        if (extensions.isNotEmpty()) d.file = extensions.joinToString(";") { "*.$it" }
        d.isVisible = true
        val name = d.file ?: return null
        lastDir = d.directory
        return File(d.directory, name)
    }

    /** Asks where to save, suggesting [suggestedName]; adds [extension] when the user left it off. */
    fun save(title: String, suggestedName: String, extension: String): File? {
        val d = FileDialog(parent, title, FileDialog.SAVE)
        lastDir?.let { d.directory = it }
        d.file = "$suggestedName.$extension"
        d.isVisible = true
        val name = d.file ?: return null
        lastDir = d.directory
        val withExt = if (name.endsWith(".$extension", ignoreCase = true)) name else "$name.$extension"
        return File(d.directory, withExt)
    }

    /** Lets the user pick a folder (for PNG export: one file per page). */
    fun folder(title: String, button: String = "Export here"): File? {
        val c = JFileChooser(lastDir).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        if (c.showDialog(parent, button) != JFileChooser.APPROVE_OPTION) return null
        return c.selectedFile?.also { lastDir = it.absolutePath }
    }
}
