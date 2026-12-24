package app.anotelly.core.ui

fun EditorState.openPdfSearch() { pdfPanel = PdfTab.Search }



fun EditorState.closePdfSearch() {

    if (pdfPanel == PdfTab.Search) pdfPanel = null

    pdfSearch.clear()

}
