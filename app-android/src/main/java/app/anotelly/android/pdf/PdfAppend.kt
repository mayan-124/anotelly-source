package app.anotelly.android.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import app.anotelly.core.model.PageSize
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*

object PdfAppend {
    private fun read(file: File): PDDocument {
        val doc = try { PDDocument.load(file) } catch (e: Exception) {
            throw java.io.IOException("Damaged or password-protected PDF",e)
        }
        try {
            require(!doc.isEncrypted) { "Password-protected PDF" }
            require(doc.numberOfPages in 1..5000) { "PDF must contain 1 to 5000 pages" }
            return doc
        } catch (e: Exception) { doc.close(); throw e }
    }

    fun inspect(file: File): List<PageSize> = read(file).use { doc ->
        doc.pages.map { page ->
            val box = page.cropBox
            require(box.width in 1f..30000f && box.height in 1f..30000f &&
                maxOf(box.width,box.height)/minOf(box.width,box.height) <= 100) { "Invalid PDF page dimensions" }
            if (page.rotation % 180 != 0) PageSize(box.height,box.width) else PageSize(box.width,box.height)
        }
    }

    /** Keep source resources alive through save. Publish only a fully readable replacement. */
    fun append(target: File, input: File, indexes: List<Int>): Int {
        require(indexes.isNotEmpty())
        val tmp = File.createTempFile("append-", ".pdf",target.parentFile)
        try {
            val start = read(input).use { src ->
                (if (target.exists()) read(target) else PDDocument()).use { dest ->
                    val offset = dest.numberOfPages
                    require(offset+indexes.size <= 5000) { "Too many PDF pages" }
                    for (index in indexes) {
                        val page = src.getPage(index)
                        val copy = dest.importPage(page)
                        copy.resources = page.resources
                        copy.rotation = page.rotation
                        copy.cropBox = page.cropBox
                        copy.mediaBox = page.mediaBox
                    }
                    dest.save(tmp)
                    offset
                }
            }
            check(inspect(tmp).size == start+indexes.size) { "Incomplete PDF" }
            Files.move(tmp.toPath(),target.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
            return start
        } finally { tmp.delete() }
    }
}
