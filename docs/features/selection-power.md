# Selection that does everything

Batch 3 of `docs/gap-audit.md`. Pick anything on a page in the quickest way, then change it, arrange
it, group it, lock it, move it between pages or send it out as a picture.

Status: **built (15 December 2026), committed as a92692a. Unit and key tests pass; nothing is checked on a tablet yet.** Written against
commit `17f08df`. The approved decisions are listed under "Decisions" near the end.

## What the best apps offer

From general knowledge of these apps, not checked in them for this spec.

- **GoodNotes, Notability:** freeform and rectangle lasso, tap to select, a selection bar with copy,
  cut, duplicate, delete, colour, thickness and "convert", drag a selection onto another page, copy
  as an image or share it, bring to front and send to back, lock a picture, group.
- **OneNote, Samsung Notes:** select by dragging a box or tapping, type filters, arrange, group,
  snap guides, copy as image.
- **Freenotes, Xodo:** select several objects, align and distribute, lock, change line width.

## What exists today

Read from `Selection.kt`, `ToolGestures.kt` and the Desk selection bar.

- A freeform loop selects what it surrounds. Strokes the loop crosses are cut at the loop. An
  element is picked when its centre is inside. Add and Remove loops work (toolbar chips, Shift and
  Alt on Windows).
- Select all on a page. Move, scale, rotate, flip, quarter turns, nudge. One undo step each.
- Copy, cut, paste, duplicate, delete. Recolour (colour only; keeps opacity).
- Send a selection to another page by menu: copy or move, as one undo step.
- A single shape, picture, sticker or text box gets eight handles and a rotate handle. Mixed
  selections get four corner handles and uniform scaling only.
- Elements can already be **locked** (a field added in batch 1 for pictures); the lasso ignores them.
- Pasting ink puts it in the middle of the visible page. Batch 1 made `Ctrl+V` and right-click paste
  *pictures* at the pointer, but pasted ink ignores the pointer.
- Handwriting can be converted from the selection (Beautify). Text, shape and picture elements have
  their own style rows.
- Drawing order: all elements except tape and hidden areas sit **under** the ink; tape and hidden
  areas sit over it; ink is in the order it was written. The user cannot change any of this.

**Missing:** rectangle select, tap to select, select by type or by "same colour", width and opacity
change, arrange, group, lock for anything but pictures, paste at a tapped point, dragging a selection
onto another page, snapping while moving ink, and copying or sharing a selection as a picture.

## What we build

Android (tablet first) and Windows get the same features.

### 1. Getting a selection

- **Selector shapes** in the Lasso options: **Freeform** (today) and **Rectangle**. Rectangle uses
  the same Replace, Add and Remove modes. **By default it cuts strokes at its edge like the loop**
  (decided); Advanced: "Select whole strokes the box touches".
- **Tap to select** with the Lasso tool: a tap picks the stroke or element under it, with a 8 dp
  touch margin on screen at every zoom. A tap on part of a group picks the whole group. A tap on a
  selected item removes it. A tap on empty space clears the selection. A tap on ink with a pen and
  with a finger behave the same.
- **What to select:** chips **Everything, Ink, Highlighter, Text, Pictures, Shapes, Stickers**,
  remembered. They filter new selections. Applied to a current selection (Advanced, "Keep only…")
  they narrow it.
- **Select similar:** with one stroke selected, "Same colour on this page" and "Same pen on this
  page" add every match.
- **Select all on page** respects the chips. Hidden strokes under converted text and locked elements
  are never selected.
- Selection works only on the page where it began. Pages not yet loaded (batch 2) are loaded before
  anything is selected on them.

### 2. Changing what is selected

A single **Style** area in the selection bar shows only what applies to the selection.

- **Ink:** colour (exists), **width** (slider and exact value, scales every stroke by the same
  factor or sets one width), **opacity**, and **pen type** among the pens that store the same data
  (ballpoint, pen, fountain, pencil, marker, brush, calligraphy, highlighter). Textured stamp
  brushes keep their own brush and only change colour, width and opacity, since their look is built
  from a preset.
- **Shapes, text, stickers, pictures:** their existing style rows stay; width and opacity apply where
  they make sense.
- Mixed selections show the shared controls only, with "Mixed" for values that differ.
- Every change is one undo step. The selection stays selected after the change.

### 3. Arrange

- **Bring to front, forward, backward, send to back**, among ink, and among elements.
- **In front of ink / Behind ink** for text boxes, shapes, stickers and pictures. Default stays as
  today (under the ink). This also lets a highlighter be sent **behind** the ink it marks.
- Tape and hidden areas stay on top, as study aids.
- Arranging changes drawing order and nothing else. Exports follow the same order.

### 4. Group and lock

- **Group** (two or more things on one page) and **Ungroup**. A group selects, moves, scales,
  rotates, copies, pastes and arranges as one. Copying a group pastes a new group. A group survives
  moving, recolouring, partial erasing and Beautify (see Format).
- **Lock** and **Unlock** for text, shapes, stickers, pictures, and groups made of them. A locked
  item cannot be selected by loop, box or tap, moved, resized, recoloured or deleted, but can be
  written over. An unlock control sits in the selection bar's lock list ("Locked items on this
  page") and on a tap of a locked item with the Lasso tool, which shows a small "Locked. Unlock?"
  chip.
- **Ink cannot be locked** in this batch (see Left for later).

### 5. Moving between pages and snapping

- **Drag a selection onto another page.** While dragging, the page under the pointer is outlined.
  On release the selection moves to that page at the dropped position, as one undo step. Hold
  `Ctrl` on Windows, or choose "Copy" in the drag's small bar on the tablet, to copy instead.
  Dropping on the gap between pages uses the nearer page. Everything is kept inside the target
  page's edges.
- **Paste where you tap:** with ink or elements on the clipboard, a tap on empty page space with the
  Lasso tool shows a small **Paste here** chip at that point. `Ctrl+V` pastes at the pointer on
  Windows (only the page middle when the pointer is off the page).
- **Snap while moving**, with guides: to the page edges and middle, to the edges and centres of
  other things on the page, and to equal spacing. **On by default for elements and groups of
  elements; off for loose ink and for groups that contain ink** (decided; one switch for each in
  Advanced). Hold `Alt` on Windows to turn it off while dragging. Works at every zoom; the distance
  is in screen pixels. Snap targets are worked out once when the drag starts, not on every move.

### 6. Selection as a picture

From the selection bar (More): **Copy as picture, Share, Save picture, Turn into picture**.

- **Copy as picture:** puts a PNG of only the selected things on the system clipboard.
- **Share:** Android share sheet; Windows Save As, with the same Explorer hand-off the exports use.
- **Turn into picture:** replaces the selected ink and elements with one picture element in the same
  place, as one undo step. The ink is gone from the page but one undo brings it back. It **obeys the
  batch 1 picture limits**: at most 4096 px on the long side, and a page holds at most **64 MiB of
  decoded pictures** (width × height × 4 bytes, summed over every picture on the page, today's
  rule in `PictureImport`). It first tries the chosen size, then smaller sizes down to 1×. If even
  that would pass the page ceiling, **it refuses before changing anything**: no ink is removed, no
  asset is added, nothing is logged, and a message says "Not enough room for a picture on this page.
  A page holds up to 64 MiB of pictures. Remove a picture, or use Copy as picture instead." The
  same refusal holds on a locked-element-only or empty selection ("Nothing to turn into a picture").
- Options (Advanced, saved): **background** Transparent (default), White, or the page's paper;
  **size** 1×, 2× (default) or 3× the page's units, never above 4096 px on the long side;
  **margin** 8 units; include a PDF page behind it (off by default).
- Tape and hidden areas are never drawn, as in every export. Dark paper only applies with "paper".
- Both platforms draw it through their existing page renderers, filtered to the selection, so it
  matches the exports.

### Settings, shortcuts, help

Saved: selector shape, type chips, rectangle option, snapping options, picture options, and the
Advanced switch "Use Ctrl+Alt shortcuts" (on by default; see the clash check below).

**Windows keys: the proposed keys are kept** (decided), subject to the clash check that follows.

| Keys | Action |
|---|---|
| `Shift+O` | Toggle Freeform and Rectangle |
| `Ctrl+Alt+G`, `Ctrl+Alt+Shift+G` | Group, ungroup |
| `Ctrl+Alt+L` | Lock or unlock |
| `Ctrl+Alt+]` , `Ctrl+Alt+[` | Bring to front, send to back |
| `Ctrl+Alt+Shift+]`, `Ctrl+Alt+Shift+[` | Forward, backward |
| `Ctrl+Alt+C` | Copy as picture |
| `Ctrl+V` | Paste at the pointer |
| `Alt` while dragging | Turn snapping off |
| `Ctrl` while dragging onto a page | Copy instead of move |

(`Ctrl+G` is Go to page and `Ctrl+[` is a quarter turn, so group and arrange use `Ctrl+Alt`.) No new
pen-button actions: button mapping is batch 6. Every action also stays on the selection bar and in
`Ctrl+K` action search, so no feature depends on a key.

### Clash check for the Ctrl+Alt keys

Done by reading `handleKey` in `AnotellyMain.kt` and from general knowledge of Windows and keyboard
layouts. **The layout rows are not verified on a machine yet**; the builder verifies them as listed
under "Tests".

**Confirmed in the code (these must be fixed by the build):**

| Finding | What it means | Resolution |
|---|---|---|
| `Ctrl+Alt+G` already opens the design-system gallery (a developer screen) | Direct clash with Group | Move the gallery shortcut to `Ctrl+Alt+Shift+F12`. It stays in Settings, Developer |
| The Ctrl branch ignores Alt for most keys: `Ctrl+Alt+C` would run Copy, and `Ctrl+Alt+[` / `Ctrl+Alt+]` would run the quarter turn, because those cases test only Ctrl | The new chords would fire two actions | Handle the Ctrl+Alt chords first and return; add "Alt not pressed" to the old Ctrl cases they overlap (`C`, `[`, `]`). `Ctrl+Alt+F` (flip top-bottom) is existing and stays |
| While typing in a sheet field, the guard lets any Ctrl chord through (`app.shell.typing && !isCtrlPressed`) | On a layout where AltGr counts as Ctrl+Alt, typing a character in the Find or title box could fire a shortcut | New chords never fire while any text field or text box has focus |
| `Ctrl+Alt+Shift+]` and `+[` currently turn the selection too | Same overlap as above | Same resolution |

**AltGr layouts.** On Windows the right Alt key (AltGr) on many layouts counts as `Ctrl+Alt`, and the
chord types a character. From general knowledge, to be verified:

| Layout | Chords that type a character | Our chords hit |
|---|---|---|
| Polish (Programmers) | AltGr+C = ć, AltGr+L = ł | `Ctrl+Alt+C`, `Ctrl+Alt+L` |
| US-International | AltGr+C = ©, AltGr+L = ø, AltGr+[ and AltGr+] = « » | `Ctrl+Alt+C`, `Ctrl+Alt+L`, both bracket chords |
| Hungarian | AltGr+G = ], AltGr+F = [ | `Ctrl+Alt+G`, and `Ctrl+Alt+F` (existing) |
| German, French, Spanish, Italian | `[` and `]` are AltGr+8 and AltGr+9 or similar, so the bracket *keys* often do not exist as such | The bracket chords are unreachable by key there. This is **not new**: today's `Ctrl+[`, `Ctrl+]`, `[` and `]` have the same problem |

**Rule that resolves it:**

1. A Ctrl+Alt chord is ignored when the event carries the AltGr flag, and when a text field has focus,
   so a character typed with AltGr is never stolen.
2. On a layout where Windows cannot tell AltGr from left Ctrl plus left Alt, the character wins over
   the shortcut. The action is still on the bar and in `Ctrl+K`.
3. The Advanced switch "Use Ctrl+Alt shortcuts" turns all of them off for anyone who still hits a
   clash.
4. No chord is changed for US layouts, which have no AltGr.

**Windows system keys.** As far as I know no Windows shortcut uses `Ctrl+Alt+G`, `L`, `C`, `[` or `]`
(the system ones are `Ctrl+Alt+Del` and `Ctrl+Alt+Tab`). Graphics-driver, game-overlay and
screen-reader keys differ per machine and were not checked; the builder tries each chord once on this
PC and reports anything that is intercepted.

A short explanation sits in the Lasso options, the arrange list, the group chip and the picture
options. The selection announces itself to screen readers ("3 strokes and 1 picture selected").

## File format and compatibility

Rule from you: old apps open new notebooks without losing ink, and the new app opens old notebooks
perfectly. **No `formatVersion` change.** Batch 1's `minorVersion` marker is raised to **2** for a
notebook that uses anything below. Older apps ignore it.

New data, all optional:

- **Stroke extension tag 6, "arrangement":** a group id string. Readers that do not know it skip it
  (the existing rule for stroke extensions).
- **Element fields** `group` (id) and `over` (true = drawn in front of ink). `locked` already exists.
- **Order** needs nothing new: ink order is the stroke list order (the add operation already carries
  an index), and element order is the element list order.
- Opacity, width and pen type are ordinary stroke brush fields. A picture made by "Turn into
  picture" is an ordinary image element.

What an older app loses if it **saves** such a notebook: group membership, "in front of ink", and
the lock on any element it re-saves. Ink, positions, order and pictures stay.

The one real risk is **ids**. Moving, recolouring and cutting ink replaces each stroke with a copy
under a new id. About 37 places in the code build a `Stroke`, and each must carry the group tag
forward, including partial erasing and the cut pieces of the lasso. This spec adds a single helper
that copies a stroke with everything it should keep, makes those places use it, and tests that none
drops the tag.

Tests, both directions:

- **Old to new:** every checked-in fixture notebook opens in the new app with all strokes, elements,
  order and locks equal.
- **New to old:** a frozen copy of the current readers opens a notebook with groups, arranged order,
  `over` elements and locked items, and finds every stroke and every element. At the end of the
  phase the real build at `17f08df` is run once on the same file.

## Edge cases to cover

- Empty selection, one point, a selection of one tiny stroke, a selection bigger than the page.
- Tap on overlapping things: the top one wins; tapping again on the same spot cycles down.
- A stroke cut by a loop that is part of a group: the pieces stay in the group.
- Nested grouping is not allowed: grouping a group flattens it into one.
- Undo and redo of every action above, one step each, and across closing the notebook. Undo of a
  move to another page puts everything back on the first page, in its first order.
- Dragging a selection between pages of different sizes, a PDF page, a custom 1.5 m page; zoom 10 %
  to 800 %; landscape; dark paper.
- Locked items with the Eraser, Beautify, "Select all", paste over them, delete the page.
- Copy of a group or a locked item to another notebook keeps group and lock but gets new ids.
- Pictures from a very large selection stay within memory limits and can be cancelled.
- Arranging while pages around are still loading (batch 2).
- Snap guides do not appear while the pen draws, and do not change stored positions beyond the
  snapped move.

## Guard tests: nothing added per frame

Batch 2 made big notebooks fast, and this batch must not undo that.

- **The batch 2 guard tests stay green, unchanged:** `MemoryGuardTest` (a frame hands the renderer
  only the strokes on screen at every zoom; culling never drops a stroke that touches the screen;
  memory notices free caches in a fixed order), `OpenGuardTest`, `StampMemoryTest`,
  `StampCacheMemoryTest`, `PerfGeneratorTest`, and the page-loading tests. A change to one of them
  to make this batch pass is not allowed; if one fails, the batch is wrong.
- **New guard tests, in the normal test run.** They count work, not time, so they do not flake:
  - **Tap select:** a tap examines only strokes whose bounds are near the point (counted through the
    same bounds index the renderer uses), never every stroke on the page. Having a selection does not
    change how many strokes a frame hands to the renderer, apart from the selected ones that are
    drawn as the drag preview.
  - **Snapping:** snap targets are built once when a drag starts. A move event does a bounded number
    of comparisons (counted) and touches **no strokes** unless snapping of ink is switched on, and
    even then it uses stored bounds, not stroke points. Frames during a snapped drag hand the
    renderer the same strokes as an unsnapped drag.
  - **Group moves:** group membership is resolved once, when the selection is made, into a set of
    ids. A frame during a group drag does no per-stroke group lookup (counted). The commit is one
    undo step and one operation batch, whatever the group's size.
  - **Selecting, arranging, locking, grouping** do not load pages other than the one acted on.
- **A measured slowdown must be reported.** At the end of the phase the builder runs
  `scripts/test.ps1 -Perf` (on request only, as decided in batch 2) on the Dense and Huge notebooks
  and compares with `docs/perf-baseline.md`. Any slowdown in scroll, zoom, writing latency, open time
  or one-stroke save is **reported in plain words with the figures**, even if it is inside the
  budget, and a missed budget follows the batch 2 budget rule: say so and propose a new one. It is
  never explained away or left out.

## Big pages and pages not yet loaded

- **A 400-stroke page** is the test case for every feature in this batch: the "Dense" generated
  notebook from batch 2 has exactly that (100 pages of 400 strokes). Tap select, loop and rectangle
  select, select all, group, arrange, style change, lock, drag to another page, paste, snapping and
  copy as picture are each run on it, at fit width and at 400 % zoom. Results: correct, one undo
  step, and no frame budget missed.
- **Pages not yet loaded** (batch 2 loads pages lazily):
  - Selecting, arranging and styling act on a page only after it is loaded. Nothing may read a
    missing page as an empty one.
  - Dragging onto a page that is not loaded: the page loads before the drop is accepted, and a drop
    on a page that fails to load is cancelled with a message and leaves everything where it was.
  - Undo and redo of a move to another page work when either page has since been unloaded.
  - Select all, "select similar" and "keep only…" work on the loaded page only and say so.
  - A group, lock or order change is never half-applied if the app is closed or killed in the middle.

## Tests for the keys

- A key-handling test sends synthetic key events (a real AWT event with the AltGr flag set, and one
  with plain Ctrl+Alt) to `handleKey` and checks: the new chord fires on plain Ctrl+Alt, does not
  fire with AltGr, does not fire while a text field has focus, and does not also run the old
  Ctrl case (no double action).
- The moved gallery shortcut opens the gallery and `Ctrl+Alt+G` no longer does.
- By hand, once each, on this PC with the Polish (Programmers), US-International, Hungarian and German
  layouts added in Windows settings: type the characters from the clash table in the Find box and a
  text box, and press each chord with a selection. Report what happened, including any chord Windows
  or a driver intercepts.

## Protected code

**None needed.** Selection with a pen or mouse in the Lasso tool already goes through the shared tool
layer, not the pen input path. A **finger long-press to select from any tool** would need the touch
router, so it is not in this batch. If a fix turns out to need a protected file, stop and ask first.

## Build order

1. Stroke helper and extension tag 6, group and `over` fields, the format tests in both directions.
2. Tap select, rectangle, type chips, select similar.
3. Style (width, opacity, pen type), arrange, group, lock.
4. Drag to another page, paste here, snapping.
5. Selection as a picture, on both platforms.

At the end: the full test run once, then the Windows self-test only after asking. Tablet checks cover
only the changed screens, with a dummy notebook.

## Tablet checklist (for the owner)

To run once on the tablet after the build, in portrait, on a dummy notebook with dummy writing and
shapes only (never a real notebook). Tick each line; write what happened if it does not match.

1. **Stylus tap select.** Lasso tool, tap one word with the stylus: only that stroke is selected.
   Tap it again: it is deselected. Tap empty space: nothing selected.
2. **Finger tap select.** Same three taps with a finger: same results, and no ink is drawn.
3. **Group, then move.** Select three strokes and a text box, Group. Tap one of them: all four are
   selected. Drag: all four move together. Undo once: all four are back in one step.
4. **Lock, then try to move.** Lock a picture. Loop around it, tap it and try to drag it: it does not
   select or move, a small "Locked. Unlock?" chip appears, and you can still write over it. Unlock
   from the chip and move it.
5. **Drag to another page.** Select a group, drag it down onto the next page: that page is outlined
   while dragging, the group lands where you let go, and one Undo puts it back on the first page.
   Repeat with Copy.
6. **Paste here.** Copy a group, tap empty space on another page with the Lasso tool: "Paste here"
   appears at the tap, and the paste lands there.
7. **Copy as picture.** With a selection, More, Copy as picture, then paste in another app: you get
   only the selected things, on the background you chose.
8. **Share.** More, Share: the Android share sheet opens with the same picture, and it matches the
   page.
9. **Large page.** Open a page with about 400 strokes and repeat steps 1 and 3: nothing lags.

## Decisions

Approved by the owner on 15 December 2026:

- The proposed Windows keys are kept, subject to the clash check above (result: kept, with the
  gallery shortcut moved, Alt added to the overlapping Ctrl cases, AltGr and typing ignored, and an
  Advanced off switch).
- Snapping is on for elements and off for loose ink.
- Rectangle select cuts strokes at its edge by default.
- Nothing is built, committed or pushed until the owner asks.

## Left for later, and why

- **Locking ink.** It would change what the pen, eraser and lasso may touch for strokes, and the
  best apps do not offer it. Locking a group of elements covers the common need.
- **Selecting across several pages at once.** The best apps select on one page; it needs a new
  selection model.
- **Convert to shape and recognised handwriting to a text box:** batches 4 and 5.
- **A sticker made from a selection:** needs a sticker library (batch 1 gap list, stickers).
- **Align and distribute commands.** Snapping covers most of it; add if asked.
- **Finger long-press select from any tool:** protected touch routing.
- **Auto "Highlighter behind ink" while writing:** batch 5, because it changes how new strokes are
  added.

## What is still shallow

Honest list, written after the build:

- **Not checked on a device.** Everything is covered by unit and gesture tests only. The Android
  share sheet, Save to Pictures, the Windows Save As and Explorer share, snapping feel, the
  drop-target outline and the tablet "Move / Copy" bar need the owner's tablet checklist.
- **Keyboard layouts not tried by hand.** The AltGr guard is tested with a synthetic event only.
  Polish, US-International, Hungarian and German layouts were not tried on the PC.
- **"PDF page behind" picture option:** the setting is stored but not shown or used. Pictures use
  transparent, white or paper backgrounds.
- **Typed width values:** each valid keystroke is its own undo step.
- **Alt and Ctrl while dragging** are read when the drag starts, not changed mid-drag.
- **Ctrl+V at the pointer** pastes under the pointer on the nearest page; with the pointer outside
  the page area it falls back to the page middle.
- **Android save below Android 10** falls back to the share sheet.
- **Perf run (16 December 2026, this PC, `scripts/test.ps1 -Perf`, Dense and Huge, two runs, compared with `docs/perf-baseline.md`):**
  - **Slower, repeatable in both runs: the first frame after a stroke.** Dense page 1: 15.9 ms in the baseline, 35.0 and 35.2 ms now. Dense page 90: 18.5 ms, now 34.8 and 38.5 ms. Huge page 1: 12.2 ms, now 22.9 and 23.7 ms. Huge page 900: 8.8 ms, now 26.0 and 24.0 ms. That is 1.5 to 3 times slower, and above 20 ms in all four cases. The stroke itself (0.4 to 0.5 ms), erase, undo and redo are unchanged. **Cause located to batch 2, not this batch:** the same figures were measured at 17f08df (batch 2 alone, same PC, one run): Dense 35.8 / 36.2 ms, Huge 22.7 / 30.0 ms. So selection power added nothing here. The likely mechanism, **not yet confirmed by a profile**, is the settled-page picture (batch 2 fix 5): a stroke invalidates it and the next frame redraws the page from its strokes.
  - **Slower, one run only:** Dense "decode every page and replay" 221 ms to 388-411 ms (Huge went the other way, 1,586 to 1,373 ms); Dense undo-history read 4.0 to 17.4 ms; Dense close 99.7 ms to 160.6 and 156.3 ms (two runs, so likely real; Huge close 170 to 137 and 141 ms is faster). Test-notebook generation also took longer (Dense 2.1 to 3.0 s, Huge 12.0 to 14.9 s), which is not a user path.
  - **Faster:** Dense open 552 to 120 and 113 ms; Huge open 2,167 to 151 and 149 ms; scroll p95 Dense 61.4 to 11.9 and 12.9 ms, Huge 35.3 to 12.3 and 12.1 ms; Dense one-stroke snapshot 517 KB to 249 KB; heap after open Dense 99 to 17 MB, Huge 437 to 15 MB.
  - **No baseline for zoom:** Dense zoom p95 11.1 and 12.2 ms, Huge 10.1 and 8.0 ms (new figures; no earlier PC figure to compare).
  - **Budget:** the only stated frame budget is 20 ms on the PC; **the frame after a stroke misses it** on Dense (35 to 38 ms) and Huge (23 to 26 ms). Proposed new budget until batch 2's cost is fixed: 40 ms on Dense, 30 ms on Huge; the real target stays 20 ms. Not changed in the baseline file. Not measured on a tablet.
- **Left for later, as in the spec:** locking ink, multi-page selection, align and distribute,
  finger long-press select.
