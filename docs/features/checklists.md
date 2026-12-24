# Checklists in text boxes

Spec written before the code, 23 December 2026.

**Best apps:** OneNote, Samsung Notes and Notability have to-do lists whose boxes tick with a tap, new lines continue the
list, and finished items are struck out.

**What we build**

- A fourth list type, **To-do**, beside bullets, dashes and numbers. Each line has a box.
- **Tick with the Text tool:** tap the box. One undo step. Tapping the words edits the text as before.
- Finished lines are dimmed and struck through.
- While typing, the line's box can be tapped too, and Ctrl+Enter still finishes. Shortcut: Ctrl+Shift+X ticks the line with
  the caret.
- Same drawing on the canvas, in PDF and PNG exports, covers and flashcards.

**Format:** `list = "check"`, and a finished line starts with `[x] ` in the stored text. An older app shows the text with that
mark and no boxes, and keeps the list type when it saves. Search ignores the mark.

**Edge cases:** wrapped lines tick as one item; empty lines have a box; turned and resized boxes hit-test in the box's own
space; changing To-do to another list removes the marks and keeps the words; locked boxes do not tick.

**Shallow:** no nesting, no automatic sorting of finished items, no due dates.

## What is still shallow

- Pressing Enter at the very start of a finished line leaves the tick on the empty line above.
- Typing `[x]` at the start of a line ticks it, and there is no way to type those characters literally in a to-do list.
- PDF boxes have square corners; the canvas and PNG round them.
- Android export and touch were compiled, not looked at.

24 December 2026: a box is ticked with any tool in hand and by screen readers (`ToDoBoxes`). The pen cannot draw on the box itself any more.
