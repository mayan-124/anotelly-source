package app.anotelly.core.storage

import java.util.zip.ZipInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/** Private snapshot. Neither the provider name nor its reported size controls the local path. */
class IncomingFile(val name: String, val file: File, val type: String) {
    fun importNotebook(store: NoteStore, save: (String,ByteArray) -> Unit): String {
        require(type == "anote")
        val c = file.inputStream().use { NotebookArchive.read(it,true) }
        require(c.report.clean && c.state.pages.isNotEmpty() && c.state.pages.size <= 5000) { "Damaged notebook" }
        val pdf = c.state.meta.pdf
        require(pdf == null || (c.pdf != null && pdf.file == "background.pdf")) { "Missing PDF" }
        for (p in c.state.pages) {
            require(p.width in 1f..30000f && p.height in 1f..30000f) { "Invalid page size" }
            require(p.pdfPageIndex?.let { it in 0 until (pdf?.pageCount ?: 0) } != false) { "Invalid PDF reference" }
            val ids = mutableSetOf<String>()
            p.background?.let { ids += it }
            for (e in c.state.elements(p.id)) {
                require(e.x.isFinite() && e.y.isFinite() && e.w.isFinite() && e.h.isFinite() && e.rotation.isFinite())
                e.assetId?.let { ids += it }
                e.sourceAssetId?.let { require(c.state.asset(it) != null) }
                e.edit?.let {
                    require(it.corners.size == 8 && it.outline.size%2 == 0 && it.outline.size <= 8192)
                    require(it.corners.all { v -> v in 0f..1f } && it.outline.all { v -> v in 0f..1f })
                    require(it.degrees in -15f..15f && it.contrast in 0f..2f && it.opacity in 0f..1f && it.brightness in -1f..1f)
                }
            }
            require(ids.all { c.state.asset(it) != null }) { "Missing picture" }
        }
        return file.inputStream().use { NotebookArchive.import(store,it,true,save) }
    }

    companion object {
        const val MAX_BYTES = 32 * 1024 * 1024
        val extensions = setOf("png","jpeg","jpg","bmp","gif","webp","heic","heif","pdf","anote")

        fun copy(name: String, input: InputStream, dir: File, mime: String? = null): IncomingFile {
            val tmp = File.createTempFile("capture-", ".tmp", dir)
            try {
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(32768)
                    var total = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_BYTES) { "File exceeds 32 MiB" }
                        out.write(buffer, 0, n)
                    }
                }
                val head = ByteArray(16)
                require(tmp.inputStream().use { it.read(head) } == 16) { "Empty or incomplete file" }
                val h = String(head, Charsets.ISO_8859_1)
                val type = when {
                    h.startsWith("%PDF-") -> "pdf"
                    h.startsWith("PK\u0003\u0004") -> "anote"
                    h.startsWith("\u0089PNG\r\n\u001a\n") -> "png"
                    h.startsWith("\u00ff\u00d8\u00ff") -> "jpeg"
                    h.startsWith("GIF89a") || h.startsWith("GIF87a") -> "gif"
                    h.startsWith("BM") -> "bmp"
                    h.startsWith("RIFF") && h.substring(8,12) == "WEBP" -> "webp"
                    h.substring(4,8) == "ftyp" && h.substring(8,12) in listOf("heic","heix","mif1","msf1") -> "heif"
                    else -> error("Unsupported or corrupt file")
                }
                val extension = name.substringAfterLast('.', "").lowercase()
                val accepted = when (type) {
                    "jpeg" -> listOf("jpg", "jpeg")
                    "heif" -> listOf("heic", "heif")
                    else -> listOf(type)
                }
                require(extension.isEmpty() || extension in accepted) { "Contents do not match the file name" }
                if (mime?.startsWith("image/") == true && mime != "image/*" || mime == "application/pdf")
                    require(mime!!.substringAfter('/') in accepted) { "Incorrect file type" }
                java.io.RandomAccessFile(tmp, "r").use { f ->
                    val size = f.length()
                    fun little(pos: Long): Long { f.seek(pos); return Integer.reverseBytes(f.readInt()).toLong() and 0xffffffffL }
                    val complete = when (type) {
                        "jpeg" -> { f.seek(size-2); f.readUnsignedShort() == 0xffd9 }
                        "gif" -> { f.seek(size-1); f.read() == 59 }
                        "bmp" -> little(2) == size
                        "webp" -> little(4) + 8 == size
                        "pdf" -> {
                            val tail = ByteArray(minOf(size, 1024L).toInt())
                            f.seek(size-tail.size); f.readFully(tail)
                            "%%EOF" in tail.decodeToString()
                        }
                        "png" -> {
                            f.seek(8)
                            val buffer = ByteArray(32768)
                            var end = false
                            while (f.filePointer < size && !end) {
                                val count = f.readInt()
                                require(count in 0..MAX_BYTES) { "Bad PNG chunk" }
                                val crc = CRC32()
                                val tag = ByteArray(4); f.readFully(tag); crc.update(tag)
                                end = tag.decodeToString() == "IEND"
                                var left = count
                                while (left > 0) {
                                    val n = minOf(left, buffer.size)
                                    f.readFully(buffer, 0, n); crc.update(buffer, 0, n); left -= n
                                }
                                require(f.readInt() == crc.value.toInt()) { "Damaged PNG" }
                            }
                            end
                        }
                        else -> true
                    }
                    require(complete) { "Incomplete or damaged file" }
                }
                if (type == "anote") ZipInputStream(tmp.inputStream()).use { zip ->
                    var entries = 0
                    var total = 0
                    val buffer = ByteArray(32768)
                    while (zip.nextEntry != null) {
                        require(++entries <= 10000) { "Too many archive entries" }
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= 64*1024*1024) { "Expanded notebook exceeds 64 MiB" }
                        }
                    }
                }
                return IncomingFile(name,tmp,type)
            } catch (e: Throwable) { tmp.delete(); throw e }
        }
    }
}
