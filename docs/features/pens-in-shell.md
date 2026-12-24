# Pens, colour and width in the new layout (UI-3a)

Scope: the Desk layout. No change to pen
input, smoothing, palm rejection or canvas input routing.

## What the best apps offer

- **Goodnotes / Notability:** a pen popover with a short row of pen types, a colour row with a "+" for
  a full picker, one width control with a live preview, and a pen-settings sheet one tap deeper.
- **Procreate / Krita:** a brush library as a side panel (grid with live stroke previews, grouped, a
  search box), a brush editor with a scratch area on top that updates as you change a slider, and
  Basic/Advanced groups with one-line explanations.
- **OneNote / Freenotes:** pinned pens ("favourites") that stay where you put them; width in points,
  typed or dragged; opacity as a slider with quick stops.
- Common to all: the page stays visible and drawable while a tool panel is open.

## What we build

**Pen popover** (294 dp wide with a mouse, up to 456 dp with a finger)
- Type row: the 5 pens you use most (starred first, then recent), each a tile with a live stroke
  preview, plus an **All pens** tile. The row order is stable: choosing a pen never reshuffles it; the
  current pen is always in it.
- **Favourites** (pen + colour + width): star saves, appended at the end, nothing shifts; × or
  long-press / right-click removes; the star is disabled when saved or when 12 are saved.
- **Width:** slider + live preview + typed value in pt. `[` and `]` still work. The 7 width dots are gone.
- **Colour:** one row of 8 dots (24 dp, 48 dp target with a finger) and a "+" dot.
- **Opacity:** slider with 100/75/50/25 stops.
- **More options** (same left edge as every other row) opens the Pen options sheet.

**Sheets** (docked beside the page, at the bottom on a compact window; not modal; Esc/Back closes one layer)
- **All pens:** search; groups Pens / Pencils / Markers / Textured / Mine; a star pins a pen into the
  quick row (max 5); an "Edit" button per pen. Page stays visible.
- **Edit brush:** live scratch area on top (draw with the pointer to try it), presets, Basic, Tip,
  Stroke (stamp brushes) and a collapsed Advanced (paper grain, pressure/speed/tilt). One line of
  explanation per control. Esc goes back to All pens.
- **Pen options:** Basic (stability, tip, sensitivity, width, concentration, handwriting prediction,
  colours); **Smooth handwriting** and **Snap shapes** (formerly the Beautify menu) with the rest time;
  Advanced groups, collapsed (ink controls, pressure curve and presets, tilt response, width range).
  Reset in the header.
- **Colour:** this pen's colours, preset grid, saved colours, recent colours, custom (square, hue
  strip, HSB and RGB sliders, hex field, Save colour, Use colour) and the eyedropper. The strip's
  colour chip and the "+" dot both open it. The duplicate Eyedropper chip in More tools is removed in
  this layout; the E/I shortcut and the action-search action stay.

**Highlighter popover:** same pattern: quick row (Fine / Normal / Wide), colours, width, opacity,
More options.
**Eraser popover:** Stroke / Point, size slider with a circle preview, filter All / Pen only /
Highlighter only, collapsed Advanced (Erase tape, Go back after erasing).

**Polish:** thin 4 dp slider track with a round 20 dp thumb (48 dp target); input-mode button is
neutral, state shown by the icon and a larger badge (18/20 dp); Find is hidden in notebooks without
searchable text; the Recall action has its own icon (eye with a check), distinct from Flashcards;
touch density: with a finger the strip tools have 48 dp targets (drawn 44 dp beside the page) and their corner triangle is a sign, not a second target, chips 40 dp tall
with a 48 dp target; Windows with a mouse stays compact.

**Saved settings:** pinned pens, recent pens, favourites, all pen/brush configs (already saved).
**Undo/redo:** these are tool settings, not page edits, so they are not on the undo stack (same as
before); Reset restores defaults; stamp presets keep their own Reset.

## Left for later, and why

- A tablet pass on real hardware (none connected).
- Drag-to-reorder of favourites and pins (the order is append-only on purpose; reordering needs a
  drag design that does not conflict with the strip).
- User-made brush import/export and a brush "Mine" group beyond duplicated presets.
- Per-pen colour sets in the quick row (the colour dots are per pen already, as before).

## What is still shallow

- Not run on a real tablet or phone: finger sizes are verified by tests with a simulated finger
  pointer, not by hand.
- On very narrow phones (<360 dp) the nine colour dots in the compact sheet are narrower than 48 dp
  (they shrink to fit one row); height stays 48 dp.
- The scratch area takes pointer input inside Compose; a Windows pen may reach it as a mouse. Pressure
  is only tested through the canvas, not the scratch area.
- Opening a sheet narrows the page area (the page is re-laid out, not covered); with a very wide page
  at 100 % zoom the user may need to scroll.
- The "Mine" group only contains duplicated stamp presets; there is no way yet to build a brush from
  scratch.
- Pen options and Edit brush share the old control logic; labels were rewritten but the ink controls'
  explanations are shorter than the best apps'.
- Highlighter/eraser Advanced groups are small (two toggles); no eraser hardness or shape.
