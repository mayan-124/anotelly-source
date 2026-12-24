# Big notebooks stay fast

Batch 2 of `docs/gap-audit.md`. Measure first, then fix what the numbers show, then lock the gains
in with tests so later batches cannot undo them.

Status: **Batch 2 closed out on 15 December 2026, with known gaps handed to a later "UI smoothness" task (below). Phase 1 fixes 1 to 5, 7 (due counts) and 10 (memory pressure) built and measured; 6 and 8 skipped by decision. Phase 2 guard and pixel tests written. Phase 1b (stamp-cache memory, pinch zoom from the settled-page picture) built and measured on both machines. Full set run once at the end; see "What is still shallow".**
Written 15 December 2026 against commit `2f94417`.

## Handoff

The session that wrote this spec only plans. **Phase 0 (measuring) and every later phase are done by
a different agent.** That agent needs exactly this:

1. **Read first:** this file, `CLAUDE.md` (speed rules, protected code, screenshot rules),
   `docs/latency.md`, `docs/gap-audit.md` (batch 2). Do not open or change the protected pen and
   input files.
2. **Generator:** build the deterministic notebook generator described under "Test notebooks" in
   Phase 0 (fixed seed, dummy strokes only, names starting `PERF-`, the eight shapes in that table),
   in shared test code, plus the debug-only loaders (Android debug build only, like `PerfStress`;
   Windows through a developer switch). Release builds contain neither. Delete the generated
   notebooks from the device afterwards.
3. **Measurements:** the "What is measured" table in Phase 0, on the tablet (portrait) and this
   Windows PC. Nothing else.
4. **Output:** `docs/perf-baseline.md`: device, build, every figure, a short list of the biggest
   costs.
5. **Stop after Phase 0 and report.** Do not start any fix until the owner has read the baseline
   and approved Phase 1.
6. **Budget rule:** the budgets below are provisional. If a budget cannot be met on the tablet, say
   so plainly in the report and propose a new budget with the measured figure behind it. Never
   change a budget quietly and never claim a missed one as met.
7. **Test script:** add `scripts/test.ps1 -Perf` (decided). It runs the generator and prints the
   table against `docs/perf-baseline.md`, **on request only, never in the normal test run** and not
   in `-Full`.
8. **Decided limits:** design for 1,000 pages and degrade gently beyond. **No history compaction in
   this batch.** Revisit it later only if the baseline shows the log is a real cost.

## What the best apps offer

From general knowledge of these apps, not checked in them for this spec.

- **GoodNotes, Notability:** notebooks of hundreds of pages open at once and scroll smoothly. Page
  thumbnails appear quickly and are cached. Ink on a page you are not looking at costs nothing.
- **OneNote:** very long notebooks and pages. Content loads as you move through it.
- **Samsung Notes, Xodo:** large files open on mid-range tablets without running out of memory.

The common ground is simple: time to open does not grow with notebook size, memory follows what is
on screen rather than what is in the file, and writing stays as responsive on page 900 as on page 1.

## What exists today

Read from the code. **No number below has been measured on a large inked notebook.**

**Opening a notebook** (`NoteStore.load`):

- Reads and decodes the stroke data of **every page** before the notebook appears.
- Reads the bytes of **every picture** into memory, whether or not it is ever shown.
- Replays the part of the edit log written after the last snapshot.
- Pictures are stored twice in the working database: once as an asset and once inside the log.

**Saving** (`NotebookSession`, `NoteStore.writeSnapshot`):

- Each edit is appended to the log straight away. A snapshot follows 2 seconds after the last edit.
- Every snapshot rewrites the **whole manifest**: all pages, all elements, all cards. It rebuilds
  the element list of every page, even when one stroke changed.
- Only changed pages have their stroke data rewritten. The cover is drawn again after every
  snapshot, even when page 1 did not change.
- The log is never shortened. Erased strokes, undone edits and picture bytes stay in it forever.

**Drawing** (both canvases):

- The page loop goes through every page each frame and skips those off screen, which is fine.
- On a visible page, **every stroke of that page is handed to the renderer every frame**, including
  strokes off screen when zoomed in. There is no stroke-level culling in the shared code, and no
  cached picture of a settled page. Stamp brushes and Android ink pens cache their own images.
- One measured fact: on the tablet, 300 Fountain-pen strokes on a page took 15 ms a frame drawn as
  vectors and 2 ms from cached images (`PerfStress`). That fix is in. Nothing similar exists for the
  other pens, shapes and text.

**Looking things up:**

- `page(id)`, `pageIndex(id)` and page-layout lookups scan the page list. Erasing a stroke scans the
  page's strokes. All are fast at 20 pages and untested at 1,000.

**The rest of the app:**

- The library asks for each notebook's due-card count by **loading the whole notebook**.
- The Pages grid draws thumbnails from the strokes each time. The database already has a thumbnail
  column and the code to set it, and nothing calls it.
- Export loads the whole notebook and has no memory limit.

**Measured so far:** the Desk against Strip frame times on one page (`docs/latency.md`), a 600-page
PDF import and search, and search on 50 pages. Nothing with hundreds of inked pages.

## What we build

### Phase 0: measure (nothing else starts before this)

**Test notebooks**, generated and made of dummy strokes only, fixed seed so every run is identical.
Names start `PERF-`. They are deleted from the device afterwards.

| Name | Shape | Why |
|---|---|---|
| Small | 5 pages, 100 strokes each | The baseline. Must not get slower |
| Dense | 100 pages, 400 strokes each | A semester of notes |
| Large | 300 pages, 400 strokes each | Several years of a subject |
| Huge | 1,000 pages, 200 strokes each | The target limit |
| Textured | 100 pages, 200 stamp-brush strokes each | Costliest pens |
| Pictures | 100 pages with one 2400 px picture each | Asset memory |
| PDF | 600-page PDF, ink on 100 pages | PDF cache and text |
| Old | 50,000 log entries, half erased or undone | Log growth |

A generator in the shared test code writes them. On Android a debug-only command loads one into the
app, in the same debug-only way `PerfStress` is installed. Release builds have neither.

**What is measured**, on the tablet (portrait, the screens that matter) and on this Windows PC:

| Measure | How |
|---|---|
| Open to first page drawn, and to fully loaded | Timestamps in the open path |
| Memory after open and after scrolling the whole notebook | Heap and native memory, Android and JVM |
| Scroll smoothness | Scripted fling through 50 pages: frame time median, 95th and 99th percentile, share of slow frames |
| Zoom smoothness | 100 % to 400 % and back, same figures |
| Writing latency on page 900 against page 1 | The existing frame-time panel and input-wait counter. Pen code is not touched |
| Pen-up to stroke stored | Time on the screen thread for one stroke, one erase, one undo |
| One-stroke save cost | Bytes written and time for the snapshot after a single stroke |
| Close time | Time to final snapshot |
| Pages grid | Time to first thumbnails; scroll smoothness over 1,000 pages |
| Library | Time to list 100 notebooks with due counts |
| Search | Time to find a word across 1,000 pages |
| Export | PDF and PNG of 1,000 pages: time, peak memory |
| Files | Size of notebook, log, pictures; backup size |

Output: `docs/perf-baseline.md`, with the device, build and every figure, plus a short list of the
biggest costs. **Stop there and report the numbers** before any fix.

**Provisional budgets** (to confirm against the baseline; a budget that the hardware cannot meet
is changed in the open, never quietly):

- Huge notebook: first page drawn within 1 second, fully usable within 3 seconds.
- Small notebook: no slower than today.
- Scroll and zoom: 95th percentile frame time at most 20 ms and under 3 % slow frames on the tablet.
- Writing latency on page 900: within noise of page 1.
- One-stroke save: bytes written independent of page count.
- Memory: grows with pages on screen, not pages in the notebook, once a notebook passes about 100
  pages.

### Phase 1: fixes, in the order the numbers justify

Each is a hypothesis from reading the code, kept only if the baseline shows it matters. Each ships
with its own before-and-after figures.

1. **Open off the screen thread, nearest pages first.** Decode stroke data on a background thread,
   the remembered page first, then outwards, so the first page is drawn at once and the rest arrive.
   Fallback if memory is still too high: pages far from view are dropped from memory and read again
   when needed. That touches every place that reads `strokes(pageId)` (search, export, grids,
   history), so it goes in only if the budgets cannot be met without it.
2. **Pictures loaded when first drawn**, not at open. The asset table is already separate. The
   decoded-picture cache is limited by bytes, not by count.
3. **Cheaper saves.** Rewrite only what changed: the page list and elements of the pages that
   changed, not the whole manifest. Redraw the cover only when page 1 changed. The notebook file
   written for export stays identical in format.
4. **Stroke culling.** A small per-page index of stroke bounds in shared code, so a frame draws only
   strokes that touch the screen. The same index speeds up the eraser, the lasso and the Pages grid.
5. **Settled-page pictures.** For pages with many strokes, draw from a cached picture while the page
   is unchanged, redrawn in the changed area when you write. Android uses the platform's recorded
   draw lists, Windows uses Skia pictures. The picture is dropped when memory is short, and is never
   larger than a set size on very big pages (custom pages go up to 1.5 m).
6. **Fast lookups.** Page id to index and stroke id to stroke by map, page-at-position by binary
   search.
7. **Library due counts** stored with the notebook's listing, updated when cards change, so the
   library never loads a notebook to count.
8. **Saved page thumbnails** in the existing thumbnail column, made while idle and dropped when the
   page changes, so the Pages grid opens quickly.
9. **Export that streams.** Page by page, bounded memory, a Cancel button, progress.
10. **Memory pressure.** Android's low-memory notices (and a size cap on Windows) free the picture
    caches, thumbnails and settled-page pictures in a fixed order, never the notebook itself.

Not every item will be built. The baseline decides.

### Phase 2: keep it fast

- **Deterministic guard tests** in the normal test run. They count work, not time, so they do not
  flake: strokes handed to the renderer per frame at a given zoom, pages decoded at open, bytes
  written by a one-stroke snapshot, due-count queries that load a notebook (must be none).
- **A timing script** (`scripts/test.ps1 -Perf`, decided) that runs the generator and prints the
  table, compared against `docs/perf-baseline.md`. It is run on request only, never in the normal
  test run and not in `-Full`.
- Pixel tests: a page drawn with the new paths is the same as drawn with the old ones, at several
  zooms and page sizes, on both platforms where a test can run.

## Simple by default, deep on request

**Default:** nothing to set. The app adapts to the notebook.

**Advanced** (Settings, "Performance"), all saved:

- Memory use: Automatic (default), Lower, Higher. Sets cache sizes.
- Draw busy pages as pictures: Automatic (default), Always, Never.
- Show the frame-time panel (the existing diagnostics switch).
- **Notebook details** in the notebook's menu: pages, strokes, pictures, size of ink, pictures and
  history on disk, and what the history could save if it were compacted.

A short explanation sits beside each setting. No new Windows shortcuts: there is no new action to
bind, and the diagnostics panel already has its switch. No pen-button action.

## File format and compatibility

**No format change is planned.** Nothing here changes what a `.anote` file holds. The new data
(thumbnails, due counts, settled-page pictures) lives only in the working database or in memory.
That means no version marker is needed, but the compatibility tests still run:

- Every checked-in fixture notebook (versions 2, 3 and 4 and the batch 1 files) is loaded with the
  old load path and the new one, and the two states must be equal: every stroke, element, card
  and picture.
- Export a notebook after the changes and the file must be byte-for-byte usable by the build at
  `2f94417`, with every stroke present.
- Working-database changes get a migration with a test that opens a database from before.

**History compaction is not in this batch** (decided). The format says nothing is ever removed from
the log. The baseline reports the log's size; compaction is reconsidered only if that size proves to
be a real cost.

## Edge cases to cover

- A notebook with no pages loaded yet when the user taps a page, goes to a page, searches, exports,
  undoes or draws. Nothing may read missing data as empty.
- Writing on a page while its neighbours are still loading.
- Undo and redo across pages that were not loaded at open.
- The notebook closed or the app killed during a snapshot or while pages are loading.
- Damaged page data: the existing full replay from the log still works, and is not made slower for
  everyone.
- Zoom 10 % to 800 %, A6 to the 1.5 m custom page, mixed page sizes, landscape, PDF pages.
- Pages with zero strokes, one stroke, 5,000 strokes; a stroke across the whole page.
- Low memory, low storage, Android restoring the app after a kill.
- Settled-page pictures after undo, eraser, lasso move, recolour, page size change and dark paper.
- Dark paper, tape, hidden areas, text and pictures drawn identically with and without caches.
- Windows with display scaling other than 100 % (untested so far) for the cached pictures.

## Protected code

**None.** The live ink layer, smoothing, input and palm code are not touched. Drawing of finished
strokes is changed, so the hand-over from a live stroke to its finished form gets a pixel test, and
writing latency is measured on page 900 to show nothing got worse. If a fix turns out to need a
protected file, stop and ask first.

## Order of work

All of this is done by the agent named in the handoff, not by the session that wrote the spec.

1. Generator, debug loaders, measurements, `docs/perf-baseline.md`. **Stop and report.**
2. Fixes in the order of measured payoff, each with before and after figures, after approval.
3. Guard tests, timing script, and the full test set once at the end of the phase.

The Windows self-test moves the mouse and takes about 3.5 minutes. Ask the owner before running it.
Tablet checks cover only the changed screens in portrait, with dummy notebooks.

## Known gaps, for a later "UI smoothness" task

Decided on 15 December 2026: batch 2 stops here. Nothing below is started. Figures are in `docs/perf-baseline.md`
("The fixed frame cost, measured on an idle view" and "Phase 1b on the tablet").

**24 December 2026:** items 1 and 2 were worked on, see [post-stroke-frame.md](post-stroke-frame.md). The tablet has not been measured since.

1. **GPU overdraw, about 17 ms per frame on the tablet, even for an empty page.** The render thread averages 17 ms a frame
   for an unchanged, ink-free view (flush 6.5 ms, swap 6.4 ms), at a 16.7 ms budget. Planned fix: draw the desk gradient, the sheets
   under each page and the page shadow once into one cached bitmap and blit that, instead of layers of transparent fills every frame.
2. **Recomposition, about 10 to 14 ms per frame.** Shell composables (`DeskShell`, `NotebookShell`, `DeskShelf`, `DeskTraysAdd`,
   `ShellDocument`, `RecallTape`, `PageToolLayer`) read `EditorState.version` or the viewport in composition, so every view change
   recomposes them. Planned fix: read those values in draw or layout lambdas, or narrow what each reads. Which of them costs most is not measured.
3. **Zoom is 2.25 x Small on the tablet** (Dense full-frame p95 92.5 ms against Small 41.1 ms). **Accepted budget: 2.5 x Small**, so it is met
   against that budget (it was 2.6 x before Phase 1b). It is not met against the earlier 1.25 x proposal, which this decision replaces.
   Gaps 1 and 2 are most of what is left of it.

## Left for later, and why

- **Tiled drawing for extreme zoom of huge pages.** Needs profiling after the settled-page pictures.
- **Notebooks over 1,000 pages as a design goal.** The design target is 1,000 pages (decided).
  Larger ones must still work and degrade gently, but are not measured.
- **Memory shared between several open notebooks.** The app opens one at a time.
- **Low-level image decoding tuning, GPU-specific paths, per-device presets.** Needs data from more
  devices than one tablet and one PC.
- **Windows touch pinch.** Pen and touch input are protected code.
- **History compaction and any screen for it.** Decided out of this batch; see above.

## Visible-page work

Ink commits, undo/redo of ink, and paper changes now retain the page layout instead of
rebuilding page positions and restarting the prefetch observer. Page insertion/removal, order
and size changes still update the layout; loaded page content still invalidates the canvas.
Windows and Android draw only the vertical page window found by exact binary edge checks,
then keep the existing horizontal clipping, draw order, and nearest-page loading rules.
Very large or ill-conditioned page coordinates can lose their inter-page gap to Float
rounding. If the real gap is not safely larger than the screen-coordinate error bound,
the canvas falls back to its original exhaustive clipping instead of missing a page.
The offscreen guard matched exhaustive clipping in 1,120 mixed page-size, gap and zoom cases
with at most 20 edge checks on a 1,000-page layout. This is a work count, not a measured
frame-time improvement. Windows compiled and its append pixel regression passed; no Android
build, tablet inspection, or live frame benchmark was part of this change.

## What is still shallow

Final, at close-out of batch 2 (15 December 2026). Figures are in `docs/perf-baseline.md`. Tests: the full set (every JVM and Windows test, Android lint, debug build) and the Windows self-test (all checks) passed once at the end; the Android unit tests that need a device and the tablet were not re-run after the last code change (memory-pressure wiring, culling helper), only built and linted.

**Not met or not fixed (known gaps, see "Known gaps" above):**
- **GPU overdraw about 17 ms per frame** and **recomposition about 10 to 14 ms per frame** on the tablet, even for an empty page. Explained from a system trace, not fixed. With them, an idle redraw takes about 33 to 40 ms full frame, so no frame-time budget in absolute terms (such as 20 ms p95) is met on the tablet.
- **Zoom is 2.25 x Small** (accepted budget 2.5 x). During a pinch the page picture is drawn scaled and soft; pages with fewer than 60 strokes, pages bigger than 2.5 screens at the new zoom, and pages that never had a picture are still drawn stroke by stroke.
- The page-shadow change (rounded rectangles instead of paths) kept, pixel-identical, but did not change the tablet's frame time.

**Built but thinly checked:**
- **Memory pressure (item 10)** frees stamp images and dabs, then settled-page pictures, in that order. Other caches (decoded pictures, PDF page bitmaps, Android stroke meshes) are not in it. The Android notices are wired and compile, but nothing sent a real low-memory notice on the tablet. The Windows heap watch is tested as a rule (thresholds) and not under a real near-full heap.
- **Textured on the tablet** opens with heap 52.8 MB of 256 MB: one run. A very long stamp stroke at very high zoom is drawn at a lower scale on small heaps (largest image 2.1 M pixels at 256 MB), so it is softer than on the PC.
- **Pixel tests** run on Windows (Skia). Android's `GraphicsLayer` picture path is covered by timings only and has not been compared by eye or by pixels against the live draw.
- **Culling** has a guard test of the rule both canvases use, and a pixel test on Windows; the Android canvas uses the same helper but its draw was not pixel-tested.

**Skipped or left, by decision:**
- Phase 1 items **6 (fast lookups)** and **8 (saved page thumbnails)** were not built; the Pages grid still draws thumbnails from strokes. Item 7 (due counts) was done earlier: the first count of a notebook still reads its manifest once (about 12 ms on the PC).
- Print and share with "all pages" and the export-selected-pages path still load the whole notebook; only file export is streamed.
- Pictures are still read whole at open, so a notebook full of photos is not covered by the page cap.
- Android PDF export: `PdfDocument` keeps every page until it is written; Huge took up to 1.4 GB on the tablet and had not ended after five minutes. Since 24 December 2026 a long notebook goes to the disk in parts of about 12,000 strokes, and `PdfJoin` puts them together by copying (PDFBox needed every object in memory and did not get to the end; it is only the second choice). On the tablet Huge took about 8 minutes with at most 216 MB of memory (5 for the pages; the joining, then 2.5 minutes, has been made quicker since) and is 681 MB; Dense (100 pages, 40,000 strokes) took about one minute and is 135 MB. These files are large because every stroke is an outline. Print and share go the same way.
- Settings screens ("Performance", notebook details) from "Simple by default, deep on request" were not built, so there is no user-facing explanation in the app for these changes: **the definition of done is not met for those parts.**
- Pen-path latency on page 900 was not measured; no protected pen or input file was touched.
- Format version is sticky at 3 after the last stamp stroke is erased. No format change was made.
- History compaction: out of this batch, as decided. The Old shape's log is 2.4 x its live ink.
- One run per figure throughout; PC 256 MB zoom figures are noisy (garbage collection).
