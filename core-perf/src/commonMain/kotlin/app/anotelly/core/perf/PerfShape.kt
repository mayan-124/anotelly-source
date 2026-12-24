package app.anotelly.core.perf

/**
 * The eight test notebooks of big-notebooks Phase 0 (docs/features/big-notebooks.md, "Test
 * notebooks"). Every notebook is made of dummy strokes only, from a fixed seed, and is titled
 * `PERF-<label>` so it can be found and deleted again ([PerfGenerator.PREFIX]).
 *
 * The spec leaves a few numbers open. They are fixed here so every run is the same:
 * - PDF: 200 strokes on each of 100 pages (the first 100 pages of the PDF).
 * - Old: 20 pages; 33,334 strokes added and 16,666 of them erased = 50,000 log entries, a third of
 *   them for strokes that are gone.
 * - Pictures: no ink, one picture per page, picture sizes 2400 px on the long side.
 */
enum class PerfShape(
    val key: String,
    val label: String,
    val pages: Int,
    val strokesPerPage: Int,
    /** Strokes are stamp-brush strokes (the costliest pens). */
    val stamp: Boolean = false,
    /** One [PICTURE_PX] picture per page. */
    val pictures: Boolean = false,
    /** Number of pages of the PDF background; 0 = a plain notebook. */
    val pdfPages: Int = 0,
    /** Total log entries for the log-growth notebook; 0 = the log holds just what was written. */
    val logEntries: Int = 0,
    /** For [logEntries]: how many of the added strokes are erased again. */
    val erased: Int = 0,
    /** For [pdfPages]: pages that carry ink (the rest of the PDF pages stay clean). */
    val inkPages: Int = pages,
) {
    Small("small", "Small", 5, 100),
    Dense("dense", "Dense", 100, 400),
    Large("large", "Large", 300, 400),
    Huge("huge", "Huge", 1000, 200),
    Textured("textured", "Textured", 100, 200, stamp = true),
    Pictures("pictures", "Pictures", 100, 0, pictures = true),
    Pdf("pdf", "PDF", 600, 200, pdfPages = 600, inkPages = 100),
    Old("old", "Old", 20, 0, logEntries = 50_000, erased = 16_666);

    val title: String get() = PerfGenerator.PREFIX + label

    /** Strokes that exist when the notebook is finished. */
    val strokesAlive: Int get() = when {
        logEntries > 0 -> logEntries - 2 * erased
        pdfPages > 0 -> inkPages * strokesPerPage
        else -> pages * strokesPerPage
    }

    companion object {
        const val PICTURE_PX = 2400
        fun fromKey(key: String): PerfShape? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) || it.label.equals(key, ignoreCase = true) }
    }
}
