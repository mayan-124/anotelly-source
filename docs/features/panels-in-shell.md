# Panels and sheets in the new layout (UI-3c)

Scope: the Desk layout. No change to pen
input, smoothing, palm rejection or canvas input routing.

## What the best apps offer

- **Goodnotes / Notability:** a page overview with select mode, add page and paper choices in the same
  view; a share sheet for export; outline and bookmarks in one side list; study sets and a timer as
  panels, not pop-up boxes.
- **OneNote / Freenotes:** find in the top bar; history as a side list while the page stays in view.
- **Procreate / Krita:** undo history as a docked list; export as a short list of formats.
- Common to all: a panel never hides the thing it is about, and one panel does not stack on another.

## What we build

### Sheets in general
One sheet at a time, docked beside the page in a wide landscape window and rising from the bottom
otherwise (the rule of the pen sheets). Not modal: the page beside or above the sheet stays usable,
and no pen stroke can start under a sheet. Esc or Back closes one layer. Opening one sheet closes the
others. Confirmations and editors appear inside the sheet, never as a second dialog.

### G. Selection bar and text bar
- Bar: **Copy, Duplicate, Delete, Recolour, Transform** (flip left-right, flip top-bottom, turn left,
  turn right), **Page** (Copy to page, Move to page) and **More actions** (Cut, Beautify, Change shape
  to, Line and fill, Fill, Text style, Select all, Show original ink, Edit text).
- Text bar: one row when the window is wide enough; above the box, below it when there is no room
  above.

### A. Pages sheet
Thumbnail grid (tap to go, hold and drag to reorder), Select mode (All, None, Duplicate, To start, To
end, Paper, Size, Delete), and Insert page, Paper, Size and Insert from as inline sections. Deleting is
confirmed inline. With no other notebook, Insert from is disabled with a hint.

### B. History and Export
- **History:** the step list, Undo, Redo, Clear history (confirmed inline), help. Stays open while you
  look at the page, pan, zoom, write and use Undo.
- **Export:** a small share sheet: PDF, PNG images, Notebook file, and a Convert handwriting to text
  switch.

### C. PDF "Document" group
- **Contents and bookmarks:** one side sheet with Outline and Bookmarks tabs; titled "Contents" only
  when the PDF has an outline, otherwise "Bookmarks" without tabs. Bookmarks are renamed in place.
- **Find:** the top bar turns into the search bar (field, previous, next, count, Aa, Whole words,
  Contents, Close).
- **Select text:** a popover with Copy, Highlight, Underline, Strikethrough, Clear, colours, More
  (strength, line thickness) and Cover and retype with its options. It also appears at picked text.

### D. Study sheet
One sheet with three tabs.
- **Recall:** Recall mode, Cover all, Reveal all, the Tape tool's options (tape or hide area, colour),
  the tape list (Show, Hide, Delete, Go), Remove all (confirmed inline).
- **Cards:** the Card tool's status and Cancel, deck numbers, review, practise, card list.
- **Timer:** the Study timer (renamed from Focus timer). Its Quiet screen switch is replaced by a
  **Start Focus mode** button.
There is no separate tape row or Recall dialog in this layout.

### E. Beautify review
A side sheet: word preview, per word a text field, Keep ink and alternatives, Light / Regular / Bold,
Straighten, Cancel and Apply. Editing converted text (Retype) uses the same sheet.

## Undo, settings, shortcuts
Each page change is one undo step. Tool choices are
saved settings. Windows keys are unchanged (Ctrl+Shift+G pages, Ctrl+H history, Ctrl+Shift+M contents,
Ctrl+F find, Ctrl+Shift+T recall, Ctrl+Shift+B beautify). Single-letter shortcuts are off while a text
field in a sheet has the focus.

## Left for later, and why
- Go to page, Zoom value, Rename notebook, and Copy / Move to page started from action search keep
  their dialogs: they were not in this phase's list.
- Dragging a sheet's edge to resize it: needs its own gesture design.
- Thumbnails of PDF page images in the grid: platform rendering work, unchanged from before.

## What is still shallow
- Nothing in this phase was tried on the tablet or with a physical pen. Finger target sizes and the bottom sheets are
  checked only in tests and in a narrow Windows window.
- Many secondary controls have no test that presses them in the new layout: see "none" in the parity table of
  `docs/progress-ui-3c.md`. Retype and the model download have no test at all.
- No screenshots of the Contents tabs, Pages select mode and inline sections, the picked-text card or a bookmark
  being renamed.
- In a short window the sheet covers most of the page: Beautify keeps only a small preview, and the selection under
  it is mostly hidden. The page does not scroll to keep the thing being edited above the sheet.
- The Transform popover can be slightly clipped when a short window has no room above or below the bar.
- The library's Focus timer dialog is unchanged (old name, Quiet screen switch); only the notebook uses the sheet.
- Flashcards are reviewed inside the sheet, with small pictures of the page; there is no full-window review.
  Card pictures still leave out PDF page images.
- A tape or card list has no way to sort or filter.
