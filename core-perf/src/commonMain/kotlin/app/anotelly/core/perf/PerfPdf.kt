package app.anotelly.core.perf

import kotlin.random.Random

/**
 * A plain text PDF made without a PDF library: [pages] A4 pages, each with 36 lines of seeded
 * words in Helvetica, and the word [NEEDLE] on about one page in 97 (for search measurements).
 * The same seed gives the same bytes.
 */
object PerfPdf {
    const val NEEDLE = "perfneedle"
    const val WIDTH = 595f
    const val HEIGHT = 842f

    private val words = listOf(
        "notebook", "ink", "page", "margin", "lecture", "chapter", "summary", "diagram", "equation", "figure",
        "table", "method", "result", "review", "question", "answer", "theory", "sample", "model", "energy",
        "force", "field", "graph", "vector", "matrix", "limit", "series", "proof", "lemma", "cell",
    )

    fun make(pages: Int, seed: Int = 7): ByteArray {
        val rnd = Random(seed)
        val out = ByteSink()
        val offsets = ArrayList<Int>()
        fun obj(n: Int, body: String) {
            while (offsets.size <= n) offsets += 0
            offsets[n] = out.size
            out.text("$n 0 obj\n$body\nendobj\n")
        }
        out.text("%PDF-1.4\n")
        // 1 = catalog, 2 = page tree, 3 = font, then a page and its content per page.
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        val kids = (0 until pages).joinToString(" ") { "${4 + it * 2} 0 R" }
        obj(2, "<< /Type /Pages /Kids [$kids] /Count $pages >>")
        obj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        for (p in 0 until pages) {
            val content = buildString {
                append("BT /F1 11 Tf 14 TL 50 800 Td (PERF page ${p + 1} of $pages) Tj T*\n")
                for (line in 0 until 36) {
                    val text = buildString {
                        repeat(9) { i ->
                            if (i > 0) append(' ')
                            append(if (line == 5 && i == 3 && p % 97 == 0) NEEDLE else words[rnd.nextInt(words.size)])
                        }
                    }
                    append("T* ($text) Tj\n")
                }
                append("ET")
            }
            obj(4 + p * 2, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents ${5 + p * 2} 0 R >>")
            obj(5 + p * 2, "<< /Length ${content.length} >>\nstream\n$content\nendstream")
        }
        val xref = out.size
        out.text("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
        for (i in 1 until offsets.size) out.text(offsets[i].toString().padStart(10, '0') + " 00000 n \n")
        out.text("trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    /** Page numbers (1-based) that hold [NEEDLE] in a PDF of [pages] pages. */
    fun needlePages(pages: Int): List<Int> = (0 until pages).filter { it % 97 == 0 }.map { it + 1 }

    private class ByteSink {
        private var buf = ByteArray(1 shl 16)
        var size = 0
            private set

        fun text(s: String) {
            if (size + s.length > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + s.length))
            for (c in s) buf[size++] = c.code.toByte() // ASCII only
        }

        fun toByteArray() = buf.copyOf(size)
    }
}
