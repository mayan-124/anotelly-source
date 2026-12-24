# Highlighter behind ink

Spec written before the code, 23 December 2026.

**Best apps:** Goodnotes, Notability and Samsung Notes draw the highlighter under the writing, so black ink stays black.
Today ours is painted in the order it was drawn, which greys the words it covers.

**What we build**

- Highlighter strokes are painted before other ink on the page, in the canvas, page thumbnails, flashcards, covers, PDF
  and PNG exports, printing and selection pictures. Order among highlighters, and among other ink, is unchanged.
- Nothing in the file changes: it is only the order of painting, so old notebooks get it and older apps still open them.
- Setting: Settings > Pen and input > "Highlighter behind ink", on by default. Off restores the drawn order.
- Drawing: the live stroke still shows on top until the pen lifts (live drawing is protected pen code).

**Edge cases:** pages with only one kind of ink reuse the stroke list, so nothing is allocated for them. The eraser, lasso,
bucket and search keep working on the drawn order. "Bring to front" on a highlighter orders it among highlighters only.
The Windows page picture may not paint a new highlighter stroke on top of old pixels, so it redraws in that case.

**Shallow:** one setting for all notebooks; no "in front" choice for a single stroke.

## What is still shallow

- While the pen is down the new highlight is on top; it goes under the ink when the pen lifts.
- A highlighter stroke added to a page with a settled picture redraws that page's picture. The cost was not measured.
- The setting is not part of the library backup's preferences.
- Pixel-checked on Windows (canvas, PNG, PDF). The Android drawing uses the same order and was compiled, not looked at.
