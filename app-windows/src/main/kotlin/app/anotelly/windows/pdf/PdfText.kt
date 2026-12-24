package app.anotelly.windows.pdf

import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PdfLink
import app.anotelly.core.model.PdfLinks
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.ui.PdfTextReader
import app.anotelly.core.ui.PdfTextSource
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.File

/** Text and outline of a PDF with PDFBox (docs/pdf-library-spike.md). Opens the file once per reader. */
class WindowsPdfReader(file: File) : PdfTextReader {
    private val doc: PDDocument = PdfFiles.open(file)
    override val pageCount: Int = doc.numberOfPages

    override fun pageText(index: Int): PdfPageText {
        if (index !in 0 until pageCount) return PdfPageText.Empty
        val text = StringBuilder()
        val boxes = ArrayList<Float>()
        fun add(ch: Char, l: Float, t: Float, r: Float, b: Float) {
            text.append(ch); boxes += l; boxes += t; boxes += r; boxes += b
        }
        fun gap(ch: Char) = add(ch, Float.NaN, 0f, 0f, 0f)
        val stripper = object : PDFTextStripper() {
            override fun writeString(string: String?, textPositions: MutableList<TextPosition>) {
                for (tp in textPositions) {
                    val u = tp.unicode ?: continue
                    val h = tp.heightDir.coerceAtLeast(tp.fontSizeInPt * 0.6f)
                    val w = tp.widthDirAdj
                    val descent = h * 0.25f
                    // PDFBox's x/y are crop- and page-rotation-adjusted. Its width and height
                    // are in the glyph's own direction, so rotate the offsets, not the origin.
                    val x = tp.x
                    val y = tp.y
                    val turn = Math.floorMod(tp.rotation - tp.dir.toInt(), 360)
                    // A ligature is one glyph for several characters: split along its baseline.
                    for ((k, c) in u.withIndex()) {
                        val a = w * k / u.length
                        val b = w * (k + 1) / u.length
                        when (turn) {
                            90 -> add(c, x - descent, y + a, x + h, y + b)
                            180 -> add(c, x - b, y - descent, x - a, y + h)
                            270 -> add(c, x - h, y - b, x + descent, y - a)
                            else -> add(c, x + a, y - h, x + b, y + descent)
                        }
                    }
                }
            }
            override fun writeWordSeparator() = gap(' ')
            override fun writeLineSeparator() = gap('\n')
            override fun writeParagraphSeparator() = gap('\n')
        }
        stripper.sortByPosition = true
        stripper.startPage = index + 1
        stripper.endPage = index + 1
        stripper.getText(doc)
        return PdfPageText(text.toString(), boxes.toFloatArray(), links(index))
    }

    /** The links of page [index]; one that cannot be read is left out. */
    fun links(index: Int): List<PdfLink> = runCatching {
        val p = doc.getPage(index); val b = p.cropBox
        p.annotations.filterIsInstance<org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>().take(400).mapNotNull { a ->
            runCatching {
                val r = a.rectangle ?: return@runCatching null; val act = a.action; val url = (act as? org.apache.pdfbox.pdmodel.interactive.action.PDActionURI)?.uri
                val d = a.destination ?: (act as? org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                val to = when (d) { is org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination -> doc.documentCatalog.findNamedDestinationPage(d); is org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination -> d; else -> null }?.retrievePageNumber()?.takeIf { it in 0 until pageCount }
                if (to == null && PdfLinks.address(url) == null) null else PdfLink(PdfLinks.shown(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY, b.lowerLeftX, b.lowerLeftY, b.width, b.height, p.rotation), to, PdfLinks.address(url))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    override fun outline(): List<OutlineItem> = outlineOf(doc)

    override fun close() { runCatching { doc.close() } }

    companion object {
        private const val MAX_ITEMS = 5000
        private const val MAX_DEPTH = 8

        /** The outline of [doc] (flat, in reading order, each with its level and PDF page index). */
        fun outlineOf(doc: PDDocument): List<OutlineItem> {
            val root = doc.documentCatalog.documentOutline ?: return emptyList()
            val out = ArrayList<OutlineItem>()
            fun walk(node: PDOutlineNode, level: Int) {
                var item: PDOutlineItem? = node.firstChild
                while (item != null && out.size < MAX_ITEMS) {
                    val page = runCatching { item!!.findDestinationPage(doc) }.getOrNull()
                    val index = page?.let { p -> doc.pages.indexOf(p) }?.takeIf { it >= 0 }
                    out += OutlineItem(item.title.orEmpty().trim(), index, level)
                    if (level < MAX_DEPTH) walk(item, level + 1)
                    item = item.nextSibling
                }
            }
            walk(root, 0)
            return out
        }

        fun source(file: File) = PdfTextSource { WindowsPdfReader(file) }
    }
}
