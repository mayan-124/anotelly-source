# PDF text tools: select, copy, mark up, cover and retype

## The one hard limit
**The PDF's own text cannot be rewritten.** The notebook never edits the PDF file. Everything here is a note on top of the page. The app says so in the tool's help text, and this document says so. Cover & retype hides text under a patch; the original text is still inside the PDF, can still be found by search and copied, and is exported unchanged under the patch. It is **not** a way to redact private information.

## What the best apps offer
- Goodnotes / Notability / OneNote: select text in a PDF and highlight, underline, strike through, copy. Highlights follow the text lines.
- Acrobat / Xodo: "edit text" rewrites text inside the PDF. We do not attempt this (fonts are subset, text is positioned per glyph).
- Whiteout + text box is the usual way to "change" text in annotation apps.

## What we build
Both tools appear only when the notebook has a PDF whose text can be read.

**Select text (`Tool.PdfText`, Windows key `M`).**
- Drag across the text (any direction, over several lines) or tap a word. The selection is the characters between the two nearest characters, shown as a blue band per line.
- A tap away from any text clears it. A page without text (a scan) says so.
- Copy (button, Windows Ctrl+C): puts the selected text on the system clipboard.
- Highlight (Ctrl+Shift+H), Underline (Ctrl+U), Strikethrough (Ctrl+Shift+X): one shape per line of text, created together as **one undo step**. They are normal shape elements: they can be picked, moved, recoloured, deleted and exported.
- Colours of highlight and line, highlight strength (Light/Soft/Strong/Solid), line thickness (Thin/Normal/Thick). Saved (`pdf.markup`).

**Cover & retype (`Tool.Cover`, Windows key `K`).**
- Tap a line of text to cover that run of text (stops at a line break or a wide gap), or drag a box to cover anything, text or not.
- Patch colour (white, cream, greys, black), patch margin, and "Type new text after".
- The patch is an opaque rectangle shape (one undo step). Then a text box opens on top of it with the covered words filled in and the font size matched to the line height. Saving the box is a second undo step. Cancel keeps only the patch.

Page text is read on demand, one page at a time, and the last 8 pages are cached. Nothing stays open while writing.

## Left for later and why
- Selecting with handles, select-all, extending a selection with Shift. Reason: needs a handle layer in both platforms.
- Matching the PDF's font, bold/italic and colour in the retyped text. Reason: font names inside PDFs do not map to fonts we can draw on both platforms.
- Colour sampling of the page under the patch (a tinted page needs a manual patch colour).
- Highlight stored as one object per selection (today: one per line). Reason: the element model has no multi-rectangle shape.
- Right-to-left and vertical text: lines are found by position, reading order follows the PDF's own order.

## December finish specification

Use existing PDFBox 3.0.8 on Windows and pdfbox-android 2.0.27.0 for selectable text. No new dependency. Like Goodnotes, select and copy before offering page annotations. Test selection and copy on the untouched text, then removal and undo after retyping. Assign new covers and replacement boxes a shared opaque ID suffix. Remove only the most recent matching pair on this page in one undoable operation. Legacy elements retain their IDs and use ordinary element deletion. Never change source PDF bytes. Scans still require manual boxes. No OCR or redaction.

## What is still shallow

New linked patches can be removed with their replacement on the current page and restored through Undo. Older overlays lack pair identifiers. No destructive rewriting, redaction or scan recognition. Device font fit remains open.
