# Recall tape: find, change and remove tape

Status: see "Built" and "What is still shallow" at the end.

## The problem

Tape (Active Recall: an opaque strip laid over an answer, tapped to lift) could be laid and
lifted, but not found or removed in any obvious way. The only removal was "Remove tape on
page", shown only while the Tape tool was picked. A tape could not be deleted on its own, the
eraser ignored it, there was no list of tapes, and nothing told the user how to get rid of one.

## What the best apps offer

Studied from public behaviour, described in our own words; nothing copied.

- **Goodnotes (study sets / tape-like covers):** tap a cover to reveal it; select it with the
  lasso to move, recolour or delete; a long-press menu with Delete; covers are erased by the
  eraser like other objects.
- **Notability / OneNote:** shapes and highlights used as covers are ordinary objects: tap to
  select, a small floating bar with colour, thickness and delete; the eraser removes them.
- **Flashcard-style recall apps:** a list of all hidden items with "show all", "hide all" and
  per-item reveal; a reset of the whole session.
- Common pattern: **selection shows its actions right next to the object**, and **every object
  can be found from a list** when it is hard to see on the page.

## What we build

### Tap a tape: select it, with a bar on it

- With the Tape tool, tapping a tape lifts it (or puts it back), as before, **and selects it**.
  A selected tape gets a highlight outline and a small bar right above it (below it near the
  page top) with:
  - **Lift / Cover**;
  - **colour** swatches (the six tape colours);
  - **width** − / + and the value in points (the strip's short side, kept centred; 6–120 pt);
  - **Delete** (red), and **×** to close the bar.
- A newly laid tape is selected at once, so the bar (and its Delete) is seen the first time.
- Tapping empty page, switching tools, or the tape going away (undo, eraser) closes the bar.
- On Windows the bar's area takes pen taps itself, so a pen tap on a button never also lays or
  lifts tape under it.

### Recall menu

A **Recall** button in the notebook's top bar (both platforms) opens the Recall menu:

- **Recall mode** switch (hidden areas covered until tapped), **Cover all** / **Reveal all** on
  this page (moved here; the Tape tool keeps them too).
- **Tape list**: one row per tape in the notebook, in page order: page number, a colour swatch
  and its colour name, and whether it is lifted; buttons **Show** (lift it), **Hide** (cover
  it), **Delete**, and **Go** (scroll to its page and select it).
- **Remove all tape on this page…** and **Remove all tape in the notebook…**, each with a
  confirmation that says how many tapes go and that Undo brings them back.
- A sentence on how tape works and how to remove it.

### The eraser removes tape

- Any eraser touching a tape removes the whole tape (whole-stroke and partial modes), as part
  of the same eraser gesture's undo step.
- Eraser options (now under Advanced) gain **Erase tape** (on by default, saved), for users who erase ink near tape
  and do not want to lose the tape.

### Undo and redo

Laying, deleting (bar, list, eraser, remove-all), recolouring and resizing tape are each one
undo step; remove-all is one step. Lifting and covering are study actions, not edits: they are
not saved and not undone (as before, and as in the apps studied).

### First-tape hint

The first time a tape is laid (ever, on this device) a one-line hint appears over the page for
a few seconds: "Tap tape to lift it or select it. Delete it from its bar, with the eraser, or
from the Recall menu." It is saved as seen and not shown again.

### Shortcuts (Windows)

- `T`: the Tape tool. `Delete` / `Backspace`: delete the selected tape. `Esc`: close its bar.
- `Ctrl+Shift+T`: open the Recall menu.
- Pen button: the eraser end and the side-button erase remove tape like the eraser tool.

### Tests

- core-ui unit tests: tap selects and lifts; bar actions (colour, width clamped and centred,
  delete) are undoable; eraser removes tape in both modes and not with Erase tape off; list
  order; Show / Hide; remove all on page and in notebook as one undo step; hint shown once.
- Windows self-test step "tape": lays tape with the pen, checks the bar and the hint, recolours
  and resizes it, deletes it from the bar, undoes, deletes with the eraser, undoes, deletes from
  the list, lays two tapes on two pages and removes all on the page and in the notebook, with
  undo and redo after each.

## Left for later, and why

- **Rotated or freehand-shaped tape**: tape stays a rectangle (the lasso can still rotate it).
- **Tape that stays lifted between sessions**, and per-tape review statistics: needs saved
  study state (a format change).
- **Tape in exports**: tape and hidden areas stay out of PNG and PDF (study aids, as before).

## Built (2026-12-08, Windows 1.4.0)

- `core-ui` `RecallTape.kt`: selection (`TapeRef`, `selectedTapeElement`), bar actions
  (`setTapeLifted`, `recolorTape`, `resizeTape` capped at 6 pt and at the strip's length,
  `deleteTape`), `allTapes`, `removeAllTape` (page or notebook, one undo step),
  `tapesHitAlong` (eraser circle against the rotated box), the first-tape hint, and the UI:
  `PageOverlays` (tape bar and hint over the page), `RecallButton` and `RecallPanel` (list,
  confirmations, help text).
- `EditorState`: `selectedTape`, `recallOpen`, `hint`, `blockedRect`; the eraser removes tape
  (one gesture = one undo step). `ToolState.eraseTape` with an **Erase tape** chip, saved
  (`eraser.tape`); the hint is saved as seen (`hints.tape`).
- Tape tool: a tap selects and lifts; a new tape is selected; the selected tape is outlined;
  Tape options gain **Tape list…**.
- Windows: pen-downs on the bar are not sent to the page (`CanvasInk` rejection); keys `T`,
  `Delete` / `Backspace`, `Esc`, `Ctrl+Shift+T`.
- Android: the same shared UI (bar, Recall menu, hint, eraser), through `NotebookScreen`.
- Tests: `RecallTapeTest` (6 cases), the existing `TapeTest`, and the Windows self-test step
  "recall tape" (33 checks, screenshots `selftest-19-tape-bar.png`, `selftest-20-recall-menu.png`).

## What is still shallow (honest list)

- **The bar's colour, width, Delete and the list's buttons were not clicked by the
  self-test**: it clicks the bar's Lift with the real mouse, checks that a pen tap on the bar
  does not reach the page, and uses the Delete key, the pen eraser and Ctrl+Shift+T for real;
  colour, width, the bar's Delete, Show / Hide / Delete in the list and the remove-all
  confirmations are called through the same functions the buttons call. Their unit tests cover
  the state changes.
- **Whether a pen tap on the bar presses the button on Windows** depends on Windows turning the
  pen tap into a mouse click for the window (as it does for dialogs). The self-test checks that
  the page ignores it; it does not check that the button fires for a pen tap.
- **Android was compiled and linted only.** The bar, menu and eraser are shared code, but
  nothing was tapped on a device, and the bar's position over the Android canvas was not seen.
- **Lift / cover is not an undo step** and is not saved (by design, see above), so "undo" after
  lifting a tape undoes the previous edit instead.
- **The bar is placed at the tape's left edge** and can run off the right side of a narrow
  window when the tape is near the right edge of the page; it is not clamped to the view width.
- **Rotated tape** (turned with the lasso): the bar and outline use its unrotated box; the
  eraser hit test does use the rotation.
- **Tape width means the short side**; a square tape changes its height.
- **The first-tape hint is per device**, not per user account.
