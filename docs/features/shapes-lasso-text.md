# Shapes, lasso and text boxes

Depth batch part B. Status: built; see "What is still shallow" at the end.

## What the best apps offer

- **Goodnotes, Notability, OneNote:** drawn shapes stay editable objects (move, resize with
  handles, turn, fill colour, line width and style, arrow heads). A shape tool with snapping to
  angles, a grid and other objects with alignment guides. Text boxes with font, size, colour,
  bold, italic, underline, alignment, lists, a background, and resizing by the box edge.
- **Lasso (Goodnotes, Procreate):** add to and subtract from a selection with more loops, rotate,
  flip, copy and paste between pages and notebooks, nudge with keys.
- **Procreate / Krita:** flip horizontal and vertical, 90 degree turns, selection action bar.

## What we built

### Shapes (`Tool.Shape`)

- New element kind `shape`. Types: line, arrow, two-way arrow, rectangle, rounded rectangle,
  ellipse, triangle, diamond, pentagon, hexagon, star. One pure geometry class
  (`ShapeGeometry`, core-model) gives the outline polylines, hit test, handle positions and
  resizing. The screen, the Windows PDF and PNG export and the Android page renderer all draw
  those same polylines, so a shape looks the same everywhere.
- Properties on the element: stroke colour, width, fill (any colour with alpha), line style
  (solid, dashed, dotted), corner radius, mirroring. Old notebooks never see them
  (optional fields, ignored when absent).
- Drag draws; a tap gives a standard 100 unit shape clamped inside the page. The shape is selected
  afterwards. With the Shape tool, tapping an existing shape picks it and dragging moves it;
  dragging empty space draws a new one.
- **Handles** on a picked shape, picture, sticker or text box: eight resize handles in the
  element's own turned frame, a rotate handle above the top edge, and for lines and arrows two
  end handles. Dragging a handle past the opposite side mirrors the element. Corner handles on
  pictures and stickers keep their shape; Shift keeps it on shapes.
- **Snapping:** line angles to a step (5, 15, 30, 45 degrees), the grid (10 to 80 units), the
  edges and centres of the page's other items and the page middle (guide lines show what it lined
  up with), equal sides (setting or Shift). Rotation snaps to 15 degree steps when close.
- Colour, fill, width and line style change picked shapes in one undo step and become the
  defaults of the next shape. All of it is saved (`shape.config`).

### Text boxes

- Style of the whole box: font family (sans, serif, mono, hand, mapped to the standard PDF
  fonts Helvetica, Times, Courier), size, colour, bold, italic, underline, left / centre / right,
  bullet / dash / numbered list (one marker per paragraph, hanging indent), line spacing, background
  colour (gives the box padding, like a sticky note).
- One line-breaking routine (`TextLines`, core-model) wraps and aligns text for the screen and
  both exporters, so wrap points are the same in the app and in the PDF.
- Resizing a picked text box: side handles change the width and the text rewraps (height follows);
  corner handles scale the writing with the box.
- Typing uses the real keyboard on Windows (a Compose text field in the edit dialog). New boxes start
  with the last style chosen (saved, `text.style`). A live preview shows the box as it will sit on the page.
- Style of picked boxes can be changed from the Lasso bar or the Text bar: one undo step each.

### Lasso

- **Add / Remove loops:** the toolbar's New / Add / Remove chips (saved) decide how the next loop
  combines with the selection; on Windows Shift adds and Alt removes. Strokes a loop cuts through are
  cut at the loop in both directions (adding the cut part back joins the stroke again).
- **Flip** left-right and top-bottom, **turn** a quarter left or right. Pictures, stickers and shapes
  mirror; text boxes only move (mirrored writing is unreadable) and keep their angle.
- **Copy / move to another page** of the same notebook (page chooser, same place on the page, one undo
  step). Copy and paste already work between notebooks (the clipboard is app-wide).
- Select all on the page.
- Windows keys: Ctrl+A select page, Ctrl+C / X / V copy, cut, paste, Ctrl+D duplicate, Delete,
  Ctrl+Shift+F flip left-right (Ctrl+Alt+F top-bottom), Ctrl+[ and Ctrl+] quarter turns, arrows nudge by 1
  (Shift: 10); S / N / O pick Shape, Text, Lasso.

## Left for later, and why

- Text editing directly on the page (caret on the canvas) and per-range formatting (one word bold).
  The box has one style; it needs a rich text field and a per-range style model.
- Check lists with tick boxes; tables.
- Snapping a pen-drawn shape (hold at the end of a stroke) into an editable shape element: the pen path is
  protected code, so the existing snap draws a plain stroke as before.
- Curved connectors and shape text labels; custom corner radius control (stored, no slider).
- Non-Latin text in the Windows PDF (standard fonts only; unsupported characters print as `?`, as before).
