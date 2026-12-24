package app.anotelly.core.model

/** A link on a PDF page: where (page units, y down, as the page is shown) and to which PDF page (from 0) or address. */
class PdfLink(val rect: Rect, val page: Int?, val url: String?)

/** A link of an exported page, in the exported page's units, to a page of the export or an address. */
class ExportLink(val from: Int, val rect: Rect, val toPage: Int?, val url: String?)

object PdfLinks {
    /** A rectangle of the PDF's own space (y up) as it lies on the page shown: crop box ([cx], [cy], [cw], [ch]) and [turn] (degrees clockwise) applied. */
    fun shown(x0: Float, y0: Float, x1: Float, y1: Float, cx: Float, cy: Float, cw: Float, ch: Float, turn: Int): Rect {
        fun at(x: Float, y: Float) = when (((turn % 360) + 360) % 360) { 90 -> (y - cy) to (x - cx); 180 -> (cw - (x - cx)) to (y - cy); 270 -> (ch - (y - cy)) to (cw - (x - cx)); else -> (x - cx) to (ch - (y - cy)) }
        val (ax, ay) = at(x0, y0); val (bx, by) = at(x1, y1)
        return Rect(minOf(ax, bx), minOf(ay, by), maxOf(ax, bx), maxOf(ay, by))
    }

    /** Addresses a reader may open; anything else in a PDF (programs, files, scripts) is left out. */
    fun address(url: String?): String? = url?.let(PageLink::web)?.url
}

/**
 * The links an exported PDF gets: those the user put on boxes and pictures, addresses written in text boxes, and those the imported PDF's pages had ([ofPdf], by PDF page).
 * Links to other notebooks and 3D views mean nothing in a PDF.
 */
fun NotebookState.exportLinks(ofPdf: (Int) -> List<PdfLink> = { emptyList() }, wordsOf: (PageElement) -> List<Pair<Rect, String>> = { emptyList() }): List<ExportLink> {
    val out = ArrayList<ExportLink>()
    for ((i, p) in pages.withIndex()) {
        p.pdfPageIndex?.let { n -> for (l in ofPdf(n)) { val to = l.page?.let { t -> pages.indexOfFirst { it.pdfPageIndex == t }.takeIf { it >= 0 } }; val url = PdfLinks.address(l.url); if (to != null || url != null) out += ExportLink(i, l.rect, to, url) } }
        for (e in drawnElements(p.id)) {
            // Linked words, turned with their box: the upright rectangle around each.
            for ((r, l) in wordsOf(e)) {
                val cs = kotlin.math.cos(e.rotation); val sn = kotlin.math.sin(e.rotation); val x = (r.left + r.right) / 2 - e.w / 2; val y = (r.top + r.bottom) / 2 - e.h / 2; val cx = e.centerX + x * cs - y * sn; val cy = e.centerY + x * sn + y * cs
                val hw = (r.width * kotlin.math.abs(cs) + r.height * kotlin.math.abs(sn)) / 2; val hh = (r.width * kotlin.math.abs(sn) + r.height * kotlin.math.abs(cs)) / 2; val at = Rect(cx - hw, cy - hh, cx + hw, cy + hh)
                when (val link = PageLink.decode(l)) { is PageLink.Page -> pageIndex(link.pageId).takeIf { it >= 0 }?.let { out += ExportLink(i, at, it, null) }; is PageLink.Web -> out += ExportLink(i, at, null, link.url); else -> Unit }
            }
            val link = e.link?.let(PageLink::decode) ?: e.text?.takeIf { e.type == ElementKind.Text }?.let(PageLink::firstIn) ?: continue
            // A turned box: the upright rectangle around it.
            val c = kotlin.math.abs(kotlin.math.cos(e.rotation)); val s = kotlin.math.abs(kotlin.math.sin(e.rotation)); val w = (e.w * c + e.h * s) / 2; val h = (e.w * s + e.h * c) / 2; val r = Rect(e.centerX - w, e.centerY - h, e.centerX + w, e.centerY + h)
            when (link) { is PageLink.Page -> pageIndex(link.pageId).takeIf { it >= 0 }?.let { out += ExportLink(i, r, it, null) }; is PageLink.Web -> out += ExportLink(i, r, null, link.url); else -> Unit }
        }
    }
    return out
}
