package app.anotelly.core.storage

import java.io.File

/** The last crash report in one small file of this device. */
class CrashFile(private val file: File) : CrashStore {
    override fun read(): String? = runCatching { file.takeIf { it.isFile && it.length() < 200_000 }?.readText() }.getOrNull()
    override fun write(text: String) { file.absoluteFile.parentFile?.mkdirs(); file.writeText(text) }
    override fun clear() { file.delete() }
}
