# Manual Beautify review

Use the selection-based conversion familiar from Goodnotes and OneNote with an original paired preview. The ink view and typeset view share page coordinates. Keep both readable on narrow sheets by stacking. Show the language when there is a choice. Retain font, straightening, alternatives, dictionary and individual Keep ink controls.

- Replace is the existing Apply action. Each retained link hides the corresponding ink until Undo or Show original ink. Reject changed or removed source strokes and stale retype requests.
- Copy text copies accepted words in line order using the existing clipboard. Leave selection, ink and undo history unchanged.
- Keep both places a separate copy below the ink, or in the next free vertical gap on the page. Preserve the original ink at its original position. Refuse if no in-bounds free region exists or PDF content cannot be checked. Use one undo transaction. Do not leave links that can hide original strokes.
- Editing a word preserves its font size and baseline. Missing glyphs keep ink available. Cancel and Escape leave the notebook unchanged. Use the existing Ctrl+Shift+B and Ctrl+Shift+O entry points.

Test the actions, mixed accepted/skipped words, changed source, copy line breaks, undo and redo, no room, stored size, save/reopen and PDF Cover and retype. Verify Desk with narrow and wide views, both platforms and different zoom values. No changes to pen routing or the file format.

## What is still shallow

Keep both uses an offset copy of the backing strokes so linked words can be restored independently. It checks the complete block against page content, refuses PDF or custom backgrounds and currently searches only below the original. Apply remains the replacement button. Very narrow screens and large language lists need visual checks. New secondary commands lack dedicated shortcuts. No new PDF text-size fix is claimed.
