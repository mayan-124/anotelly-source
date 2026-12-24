# Editing tools in the new layout (UI-3b)

Scope: the Desk layout. No change to pen
input, smoothing, palm rejection or canvas input routing: every new control sits *over* the page
and tells the pen to stay off its rectangle (the same mechanism the pen popover uses).

## What the best apps offer

- **Goodnotes / Notability:** lasso with a floating action bar at the selection (copy, cut, delete,
  duplicate, colour, convert); shapes chosen from a small grid with line and fill controls; text typed
  straight onto the page with a formatting bar; stickers and pictures behind one "add" button.
- **Freenotes / OneNote:** a lasso with add/remove modes; a "change shape" action on a picked shape;
  list and font controls on the text bar.
- **Procreate / Krita:** fill (bucket) with a threshold / gap control and a colour; transform actions
  (flip, rotate 90°) on the selection bar.
- Common to all: the page stays visible while a tool panel is open; editing happens on the object, not
  in a dialog that hides the page.

## What we build

### A. Fixes from the tablet
- **Sheets:** bottom sheets over the page when the window is narrower than 840 dp or taller than wide;
  beside the page only in wide landscape windows. A bottom sheet blocks Windows pen strokes under it.
- **Pen popover:** must fit a 520 dp tall window without scrolling. Empty Favourites is one line (hint
  and star), the width preview is smaller, Opacity is the four quick stops plus a typed value, and with
  finger-size controls the six pen tiles share one row.
- **Frame-time panel:** hidden in the new layout unless Settings → Pen and input → Diagnostics turns it
  on. (It was also the "dark notch" beside the popover: the panel peeked out from behind it.)
- **Input-mode button:** icon centred, badge inside the button.
- **Performance:** page redraw, input wait and frame gap with 400+ strokes, old vs new layout; the page
  canvas must not be recomposed because the shell's own state changes.

### B. Lasso and selection
- **Lasso popover:** New / Add / Remove and one line of help.
- **Selection bar** next to the selection: Copy, Cut, Duplicate, Delete, Flip left-right, Flip
  top-bottom, Turn left, Turn right, Recolour (swatches), Copy to page, Move to page (page list),
  Beautify (handwriting to text), and for picked shapes Change shape to, Shape style and Fill, for
  picked text boxes Text style. What does not fit, plus Select all, Show original ink and Edit text,
  goes in the "…" overflow. Sub-panels open beside the bar, inside the same layer: Esc closes the
  panel first, then the selection.
- **Paste** is in the page's right-click / long-press menu, the page pill menu, Ctrl+V and action
  search; with an empty clipboard it is disabled with "Nothing copied yet".

### C. Shapes
- **Shape popover:** a grid of the drawable shapes (drawn icon and name). There are 11: Line, Arrow,
  Two-way arrow, Rectangle, Rounded, Ellipse, Triangle, Diamond, Pentagon, Hexagon, Star. (The 12th
  type, "Filled area", is made only by Fill.)
- **Line:** colour dots, width slider with typed value, Solid / Dashed / Dotted.
- **Fill:** No fill, colour dots, strength (Light / Soft / Strong / Solid).
- **More options:** snap to angles / other items / grid, angle step, grid size, equal sides, help.
- Choosing a type only sets the next shape. A picked shape changes type only through **Change shape
  to** in the selection bar. Line and fill choices apply to picked shapes (one undo step) and to the
  next shape.

### D. Text
- Placing or tapping text (the existing Text-tool gesture) opens an **editing box on the page**, at the
  box's place, size, turn and zoom, with a **formatting bar** above it (below when there is no room):
  size, bold, italic, underline, alignment, list type, font (Sans, Serif, Mono, Hand), colour, More
  (line spacing, background), Delete (existing box), Cancel and Done.
- Done, Esc / Back, Ctrl+Enter, choosing another tool, placing another box or leaving the notebook
  **keeps** the text; only Cancel discards. Empty text removes the box. One undo step per edit.
  Ctrl+B / I / U work while typing. The page moves up when the box would be under a phone keyboard.
- **Text popover:** the defaults for the next box (size, style, alignment, list, font, colour, line
  spacing, background), saved.

### E. Insert and Fill
- **Insert popover:** Picture, then the stickers as a grid with names and their colours, then Recall
  tape, Flashcard card and Add page. Sticker and colour are saved.
- **Fill popover** (More tools → Fill; also the options of More tools while Fill is selected): colour,
  strength, gap closing, More (closed shapes, loops of ink, page edge), help.
- **Fill in the selection bar** for picked closed shapes: colour, No fill, strength; one undo step.

## Undo, settings, shortcuts
Every change to the page is one undo step. Tool choices are
settings, not undo steps. Saved: lasso mode, shape, bucket and text defaults (now with text size and
colour), sticker and sticker colour. Windows keys are unchanged; the new actions are also in action
search (Ctrl+K).

## Left for later, and why
- Moving or resizing the box while typing (use the Lasso): needs its own handles and gesture design.
- Rich text inside one box (per-word bold): the note format stores one style per box.
- Drag-and-drop of pictures and stickers from the popover: needs drag support over the canvas input.
- A tablet pass on real hardware when one is connected.

## What is still shallow

- **Not tried on a tablet.** None was connected. Finger sizes, the sheets, the phone keyboard pushing the page up, and
  the whole text box are checked only by tests and in the Windows app.
- **Not tried with a physical pen.** The controls register the rectangles the pen must stay off, as the pen popover
  does, but a real pen was not used on the new bar, panels or text box.
- **The typing box and the finished box can wrap differently.** The field uses the platform's text layout, the page
  uses the shared line breaker, so a long line may break at another word after Done.
- **The text bar** goes where nothing is written (above, below, at the head or the foot of the page area); on a full page it still covers something. For a turned box it is placed as if the box were straight.
- **While typing**, Ctrl+Z undoes typing inside the field only; page undo is on the top bar.
- **Short windows scroll.** At 820 x 560 the Shape popover shows Fill only after scrolling, the Insert and Text
  popovers scroll too, and the "Change shape to" panel can cut its last row.
- **A popover over the page takes the first tap** to close itself; the next tap draws, fills or places. Choosing a
  sticker closes the Insert popover by itself.
- **The selection bar** has words under its buttons on a touch screen; the picture bar still has icons only.
- **Paste** from the page menu puts the copy in the middle of the view, not where you right-clicked (as before).
- **Copy / Move to page from action search** uses the shared page list dialog; the selection bar has its own.
- **Select text's popover** (PDF) still holds the old row of options; it was not part of this phase.
- **Fill colour swatches look dim in the dark theme**, because they show the strength over the dark panel.
