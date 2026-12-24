# Undo, redo and the history panel

## What the best apps offer
- Procreate, Goodnotes, Notability: undo and redo buttons; Procreate and Goodnotes also have finger-tap
  shortcuts (see `finger-tap-undo.md`).
- Krita and Photoshop: a history list. Each step has a name and an icon, and clicking one takes the
  document to how it was after that step. Redoing stays possible until a new edit is made.
- Most note apps keep undo only while the notebook is open. A few keep it across sessions.
- OneNote and desktop apps: Ctrl+Z, Ctrl+Y, Ctrl+Shift+Z.

## What we build
**Steps.** Every user action is one step with a kind (stroke, erase, move, paste, colour, text, object,
page, notebook, flashcard) and a short name ("Stroke", "Erase", "Move selection", "Delete page 3",
"Convert to text"). One eraser drag is one step. A lasso move, resize or rotate is one step.

**History panel** (toolbar button "History", `Ctrl+H` on Windows):
- the steps, newest first, each with a drawn icon, its name and how long ago it happened;
- steps that were undone are shown dimmed above a "now" line; tapping one redoes up to it;
- tapping any older step undoes back to just after it; "Start of the history" goes back to before the
  oldest kept step. Every step on the way is undone or redone one by one, so Redo works afterwards;
- a line "N steps kept (the most is LIMIT), M can be redone";
- Undo, Redo and Clear history (with a confirmation) buttons; a short explanation of what the panel does
  and that nothing is lost by going back.

**Saved history.** Undo and redo survive closing and reopening a notebook. The history lives in the
notebook's operation log as *history marks* (op type 13, see `note-format.md`): one mark after each step,
undo, redo or clear. When a notebook opens, the end of the log is read and the marks are replayed into the
undo and redo stacks. No new table, no format version change; old readers keep the marks as unknown
operations and ignore them. Backups and exported notebooks carry the history too.

**Limit.** Steps kept per notebook, in Settings → Undo and redo: 50, 100, **200**, 500 or 1000. The limit
only decides how far back Undo reaches: the log keeps every operation, so lowering it hides the oldest
steps and raising it again brings them back on the next open. The panel and Settings state the number kept
and the limit.

**Advanced (Settings → Undo and redo):** steps kept; "Keep the history after closing" (off: every notebook
opens with an empty history, and what was saved is forgotten for good); the finger-tap options.

**Edge cases.**
- Undo after Beautify shows the original ink again and removes the converted words; redo converts again.
- Undo after an erase puts each stroke back in its old place in the drawing order (new trailing field
  `index` on `addStroke`), so a highlighter stays under the writing.
- Undo of adding a page deletes it; undo of deleting a page brings back the page, its ink and its elements.
- A new step clears redo (also in the saved history). Nothing automatic does: flashcard reviews and other
  changes without a step (`performWithoutUndo`), snapshots, autosave, zooming, scrolling and edits that
  change nothing leave redo alone.
- While an eraser gesture is in progress, Undo and the panel do nothing. While a selection is being
  dragged (lasso move, resize, rotate), Undo first cancels the drag; the next Undo undoes the last step.
- Ctrl+Z, Ctrl+Y and Ctrl+Shift+Z do nothing while a dialog is open over the page (the history panel is
  fine), so a dialog's content cannot change under it.
- Notebooks written before this version have no saved history; it starts empty.

## Keyboard (Windows)
`Ctrl+Z` undo · `Ctrl+Y` or `Ctrl+Shift+Z` redo · `Ctrl+H` open or close the history panel.
The pen's side button already has other jobs (erase, previous pen, colour pick) and is not used for undo.

## Left for later and why
- Press and hold Undo for repeated undo: the panel and Ctrl+Z repeat cover it; hold-to-repeat needs a
  gesture on every toolbar button.
- Undo of library actions (delete or move notebook): those live outside the notebook's log.
- A branching history (keeping redo steps after a new edit): the simple linear model is what users expect.
- Scrolling the page to where a step happened.

## What is still shallow
See `docs/progress-depth-history.md`.
