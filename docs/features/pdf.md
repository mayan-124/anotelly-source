# PDF: import, annotate, search, outline, bookmarks, export

Status: depth batch C. See `docs/progress-depth-pdf.md` for what is still shallow.

## What the best apps offer
Goodnotes, Notability, OneNote and Xodo import a PDF with each page's real size, let you write on
it, search its text (with the matches marked on the page), show its outline and thumbnails, let you
bookmark pages, and export the pages with the writing on top. Some convert handwriting to text.

## What we built
- **Import with correct page sizes**: each page uses its crop box and rotation (already in
  `PdfFiles.pageSizes`). Tested with A3 to A5, Letter, odd sizes and every rotation.
- **Annotate**: all tools write on PDF pages; ink is stored in the op log, the PDF is never changed.
- **Search** (Ctrl+F or the Find button): searches every page in the background (progress bar, first
  match shown at once), match case, whole words, next/previous (Enter, Shift+Enter, F3, Shift+F3).
  All matches on a page are drawn as yellow marks, the current one orange. A scanned PDF says it has
  no text. Page text is cached (4 M characters) so searching again is fast.
- **Outline and bookmarks** (Contents button, Ctrl+Shift+M): the PDF's own outline with levels and
  page numbers, and the user's bookmarks. A bookmark is a small element on the page (red ribbon at
  the top right, not exported as a drawing), so adding, renaming and removing are undoable and
  saved. Ctrl+B toggles a bookmark on the current page. Beautify stays on Ctrl+Shift+B.
- **Export**: PDF export now writes an outline: the source PDF's outline (entries whose page is still in
  the notebook; levels kept) plus bookmarks under "Bookmarks". Export dialog has
  "Convert handwriting to text (PDF and PNG)": the notebook is copied in memory, read and typeset
  with the same pipeline as Beautify, and exported; the notebook itself is unchanged.
- **Large PDFs**: pages are rendered one at a time in a bounded cache (160 MB); import reads only
  sizes; search reads one page at a time. A 600-page test PDF imports in under 5 s, is searched in under
  30 s and page 600 renders without reading the others.
- **Libraries**: Windows PDFBox 3; Android uses the platform `PdfRenderer` for drawing and
  PDFBox for Android (Apache-2.0) for text and outline, with the same extraction code.

## Left for later
- Selecting and copying PDF text, links inside PDFs, form fields.
- OCR for scanned PDFs.
- Outline written into the exported PDF on Android (the platform `PdfDocument` cannot write one).
- Source PDF pages as vector in the Android export.
