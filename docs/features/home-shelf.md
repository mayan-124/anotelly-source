# Home: the library as a place to start from

Spec written before the code, 23 December 2026. Code: `core-ui/.../DeskLibrary.kt`, `HomeToday.kt`, `ShelfSelect.kt`,
`NotebookCover.kt`. Builds on `library-shelf.md` and `desk-shell.md` 14.2.

## What the best apps offer

- **Goodnotes, Notability:** pick up the last document in one tap, multi-select with move, duplicate and delete, grid and
  list views, chosen covers and colours, a quick note that skips the setup dialog.
- **OneNote, Samsung Notes:** quick note from the launcher, pinned and recent rows, delete with undo.
- **Anki, Duolingo:** the home screen says what is due today and shows a streak.

## What we build

1. **Today** (All filter, no search): three cards. *Continue* (last opened notebook with its cover), *Review* (cards due
   in the whole library, counted without opening a notebook), *Your week* (seven days, the streak; see `study-flow.md`).
2. **Quick note:** one tap makes a notebook named with the date and time, on the default paper, in the open folder, and
   opens it. Also Ctrl+Shift+N on Windows and a long-press shortcut on the Android app icon.
3. **Views:** grid with small, medium or large covers, or a compact list. Sort and cover names as before. Saved.
4. **Covers:** each notebook can have a colour (12) and a style (Cloth, Band, Label, Dots, Stripes, Plain). Default: a
   colour picked from its id, as before. The choice is stored in the notebook, so it travels with files and backups.
5. **Select several:** Select in the tool row, or long-press a book. Bar: All, Move, Favourite, Tag, Duplicate, Delete.
6. **Duplicate** a notebook with its pages, pictures, cards, PDF and history, under a new id, " (copy)" added.
7. **Delete with Undo:** goes to Trash at once with an Undo message. No question first; permanent delete still asks.
8. **Header:** one row of real actions and small round buttons for timer, Trash and Settings, so the shelf starts higher
   on a phone.
9. **Refresh in place:** the shelf stays on screen while it reloads and keeps its scroll position.
10. **Windows keys:** Ctrl+N new, Ctrl+Shift+N quick note, Ctrl+F search, Ctrl+A select all while selecting, Delete, Esc.

**Advanced (View menu):** cover size, cover names, Today on or off, streak on or off.

## Format

`cover` in the manifest and a `cover` meta key in the log, value `style:RRGGBB`. Older apps ignore both and keep the
notebook; the new app reads older notebooks as "default". The listing keeps a copy in a new column (schema 4).

## Edge cases

Unknown cover style or colour from a newer app: drawn as the default, the stored value is kept. A selected notebook that
disappears is dropped from the selection. Bulk edits run as one job; one failure reports and the rest go on. Duplicate of a
PDF notebook copies the PDF first; without the PDF the copy is not made. Quick notes made in the same minute share a title.

## Left for later, and why

- Drag a book onto a folder: needs drag on a scrolling grid on both platforms.
- Cover pictures from a file: the first page is already the label; needs asset handling in the listing.
- Undo for move, rename and tags in the library: the edits are in each notebook's log, but there is no library history.

## What is still shallow

- **No device check.** Built and unit-tested on this PC. The Android app was compiled and linted, not run on the tablet: touch
  sizes, the launcher shortcut and long-press selection have not been tried by hand.
- The library backup restores covers (they are in the notebooks) but not the shelf's own look, the streak or the highlighter setting.
- Due counts are read again whenever the list changes; the time for a library of thousands of notebooks was not measured.
- Quick note always uses the default paper; there is no separate quick-note paper or folder.

24 December 2026: move, rename, tags and favourites offer Undo in the message (one step, until the message goes; the star on a single book asks nothing). Books are dragged onto a folder, "No folder" or Favourites: with a mouse at once, with a finger after holding. Pictures from a file as covers are still missing.
