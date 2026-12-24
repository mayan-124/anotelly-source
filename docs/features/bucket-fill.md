# Paint bucket and shape fill colour

## What the best apps offer
- Procreate / Krita / Clip Studio: tap inside a closed outline to flood-fill it. "Gap closing" bridges small holes in the outline. Fill sits on its own layer under the line art. A tap on an existing fill recolours it.
- Goodnotes / Notability: no true bucket. Shapes have a fill colour in the shape inspector.
- OneNote: shapes have fill and outline colour as two separate controls.

## What we build
**Shape fill colour (Shape tool).** The Fill section is named "Fill colour". It has its own swatches, a "No fill" chip and a "Fill strength" row (Light, Soft, Strong, Solid), independent from the outline colour. It is the first thing under the type chips.

**Paint bucket (`Tool.Bucket`, Windows key `G`).**
- Tap inside a closed shape: the shape gets the fill colour (one undo step).
- Tap inside a closed loop of ink, or an area bounded by ink and shape lines: a new filled area (a `region` shape element) is created under the ink. One undo step.
- Tap inside a shape that ink cuts into pieces (less than 85 % of the shape's area is left in the loop): only the tapped piece is filled.
- Tap on an existing filled area again: it changes colour.
- Colour: the current pen colour. Strength: Light / Soft / Strong / Solid.
- Gap closing: Off / Small (6) / Medium (14) / Large (28) page units. A gap wider than the setting leaves the area open and the bucket says "Not closed" and does not fill.
- "More": fill closed shapes, fill loops of ink (each can be turned off), and "Page edge closes an area".
- The highlighter never stops a fill. Ink pens and shape lines do. The fill never leaks outside the page unless "Page edge closes an area" is on.
- Settings are saved (`bucket.config`) and the same on Android and Windows.

**How it works.** `core-ink/RegionFill`: the page is rasterised on a grid of about 1000 cells on its long side. Walls (ink strokes at their pen width, shape outlines) are drawn into it, widened by half the gap setting. A scanline flood fill runs from the tapped cell. The area's boundary is traced along the cell cracks, simplified with Douglas-Peucker and stored as a normalised polygon in the element's `text` field. It is drawn, exported to PNG and PDF, moved, scaled, rotated and copied like any shape (all four renderers use `ShapeGeometry.outline`).

**In-app explanation.** The bucket's option bar says what it does ("BUCKET_HELP") and what the gap setting means.

## Left for later
- Filling the holes inside an area (an "O" shape fills as a disc). Reason: needs even-odd polygons in all four renderers.
- Anti-aliased tight fit: the polygon follows the grid (about 0.6 page units on a letter page); very small areas (< 4 cells across) are refused as "Too small".
- Fill on ink strokes that are not closed by gap closing alone (a spiral).
- Tolerance fill by the colour of a PDF's drawing (we do not read the PDF's pixels).
