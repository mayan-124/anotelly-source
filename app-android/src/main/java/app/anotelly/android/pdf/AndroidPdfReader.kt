package app.anotelly.android.pdf

import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PdfLink
import app.anotelly.core.model.PdfLinks
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.ui.PdfTextReader
import app.anotelly.core.ui.PdfTextSource
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

/**
 * Text and outline of a PDF on Android. The platform's PdfRenderer draws pages but cannot read
 * text, so this uses PDFBox for Android (Apache-2.0, a port of the PDFBox the Windows app uses)
 * with the same extraction as the Windows reader: the same text, the same boxes, the same results.
 * [com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init] must have run once.
 */
class AndroidPdfReader(file: File) : PdfTextReader {
    private val doc: PDDocument = PDDocument.load(file)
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
                    val h = maxOf(tp.heightDir, tp.fontSizeInPt * 0.6f)
                    val l = tp.xDirAdj
                    val w = tp.widthDirAdj
                    val top = tp.yDirAdj - h
                    val bottom = tp.yDirAdj + h * 0.25f
                    for ((k, c) in u.withIndex()) add(c, l + w * k / u.length, top, l + w * (k + 1) / u.length, bottom)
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
        p.annotations.filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>().take(400).mapNotNull { a ->
            runCatching {
                val r = a.rectangle ?: return@runCatching null; val act = a.action; val url = (act as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI)?.uri
                val d = a.destination ?: (act as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                val to = when (d) { is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination -> doc.documentCatalog.findNamedDestinationPage(d); is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination -> d; else -> null }?.retrievePageNumber()?.takeIf { it in 0 until pageCount }
                if (to == null && PdfLinks.address(url) == null) null else PdfLink(PdfLinks.shown(r.lowerLeftX, r.lowerLeftY, r.upperRightX, r.upperRightY, b.lowerLeftX, b.lowerLeftY, b.width, b.height, p.rotation), to, PdfLinks.address(url))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    override fun outline(): List<OutlineItem> {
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

    override fun close() { runCatching { doc.close() } }

    companion object {
        private const val MAX_ITEMS = 5000
        private const val MAX_DEPTH = 8

        fun source(context: android.content.Context, file: File): PdfTextSource {
            com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
            return PdfTextSource { AndroidPdfReader(file) }
        }
    }
}
