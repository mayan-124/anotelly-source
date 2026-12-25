package app.anotelly.windows.app

import app.anotelly.core.storage.FolderPlace
import app.anotelly.core.storage.SyncException
import app.anotelly.core.storage.SyncPlace
import app.anotelly.core.storage.WifiPlace
import app.anotelly.core.storage.WifiServer
import app.anotelly.core.storage.newPairingCode
import app.anotelly.core.storage.writeWhole
import app.anotelly.core.ui.HostedSync
import app.anotelly.core.ui.SyncPlatform
import java.io.File

class WindowsSync(private val files: AppFiles, private val choose: () -> File?) : SyncPlatform {
    override val deviceName: String = (System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: "Windows PC").take(60)
    override val folderHint = "Choose the same folder on each device: one that OneDrive, Google Drive, Dropbox or Syncthing keeps in step."
    override val canHost = true
    private val own get() = File(files.home, "sync")
    override fun folder(where: String): SyncPlace {
        if (where.isEmpty()) return FolderPlace(own)
        val f = File(where)
        // A drive that is not plugged in must not become an empty folder somewhere else.
        if (!f.isDirectory) throw SyncException("The sync folder is not there. Is the drive connected?")
        return FolderPlace(f)
    }
    override fun chooseFolder(done: (String) -> Unit) { choose()?.let { done(it.absolutePath) } }
    override fun connect(address: String, code: String): SyncPlace = WifiPlace(address, code)
    override fun host(code: String, used: () -> Unit): HostedSync {
        val s = WifiServer(FolderPlace(own), code, onUse = used)
        val port = if (s.port == WifiServer.PORT) "" else ":${s.port}"
        return HostedSync(WifiServer.addresses().map { it + port }) { s.close() }
    }
    override fun newCode() = newPairingCode()
    override fun readPdf(id: String) = files.pdfFor(id).takeIf { it.isFile }?.readBytes()
    override fun writePdf(id: String, data: ByteArray) { files.pdfFor(id).writeWhole(data) }
    override fun hasPdf(id: String) = files.pdfFor(id).isFile
}
