# Smart pen: snapped shapes, straight highlighter, scribble to erase

Spec written before the code, 23 December 2026. Runs on the finished stroke only; pen input, smoothing and palm rejection are untouched.

**Best apps:** Goodnotes, Notability and Samsung Notes snap a shape when the pen rests at the end, keep it editable, straighten
highlighter lines with a toggle, and rub out ink that is scribbled over, with undo.

**What we build**
1. Hold to snap knows more: line, arrow, rectangle and square (also turned), ellipse and circle, triangle, diamond, pentagon,
   hexagon and star.
2. A snapped shape becomes an editable shape in the pen's colour and width: handles, line style, fill and Change shape.
   Highlighter and textured pens keep ink, as their look is in the stroke. "Keep snapped shapes editable" turns this off.
3. Straight highlighter: a nearly straight highlighter stroke is straightened, and made level when it is within 7 degrees.
4. Scribble to erase: rubbing back and forth over ink with an ink pen removes the strokes under it. One undo step; Undo is
   offered at once. The scribble must turn back at least four times and cover most of a stroke. Otherwise it stays as ink.
5. Clear one kind: the eraser tray removes all ink, highlighter, text, pictures, shapes or tape from the page in one step.

**Settings:** three switches in the pen and highlighter trays' options and in Settings > Pen and input. Saved.

## What is still shallow

- The shape appears when the pen lifts, not while it rests: a live preview needs the protected pen code.
- A triangle that is far from isosceles stays as clean ink or as written; the shape tool has no free triangle.
- Recognition was tuned on simulated shaky strokes (93 percent or better in the test), not on a real pen.
- Snapped lines have one even width; the pen's thick and thin is lost when a shape is made editable.
- Scribble to erase leaves shapes, text and pictures alone, and is not measured on real handwriting.
