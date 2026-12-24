# Pages and zoom (depth batch, part A)

Status: spec written 2026-12-10, before the code. The honest status list is at the end and is
updated after building (and in `docs/progress-depth-pages.md`).

## What the best apps offer

- **Goodnotes / Notability**: a thumbnail sidebar or grid; drag a thumbnail to reorder; select
  several pages and move, copy, delete or export them; insert a blank page before or after; many
  page sizes (A4, A5, Letter, custom, landscape); change the size or paper of one page; "fit
  page" and "fit width"; double-tap to zoom; kinetic scrolling; a remembered zoom per document.
- **OneNote**: page sizes including an infinite canvas (not planned here).
- **Procreate / Krita**: smooth animated zoom, "fit to screen", "actual size", and a typed zoom value.

## What we build

### Pages
1. **Thumbnail grid** (`PagesPanel`): every page as a thumbnail with its paper, PDF image-free
   background pattern and a cheap sketch of its ink and elements. The grid is lazy, so a
   500-page notebook only builds the visible thumbnails.
2. **Drag to reorder**: long-press (or pen/mouse drag on Windows) a thumbnail and drag it between
   others. The drop position is computed from the thumbnail rectangles (`GridReorder`, tested).
   One drag is one undo step. Multi-select drags move the whole selection.
3. **Multi-select**: a "Select" mode with tap to select, "Select all", "Select none". Actions on the
   selection: duplicate, delete, move to start, move to end, change paper, change size.
4. **Insert page**: before or after the current page, or after any thumbnail, with a choice of
   paper and size ("same as this page", "notebook default", any size from the size list).
5. **Duplicate** (copies ink, elements, assets) and **delete** (with a confirmation naming how many
   pages; the last page cannot be deleted; undo restores) work for one or many pages as one step.
6. **Page sizes**: A3, A4, A5, A6, B5, Letter, Legal, Square, 16:9 slide, and **custom** width and
   height (in mm, cm, inches or points, 20 mm to 1.5 m), each **portrait or landscape**. New
   notebooks use the size from the new-notebook dialog; the default for new notebooks is a
   saved setting (any size, not just A4 / Letter).
7. **Per-page size change** (`SetPageSize` operation, op type 14, undoable): the writing stays
   where it is (top-left anchored) by default; Advanced: "scale the writing with the page" and
   "centre the writing". PDF pages cannot be resized (they follow the PDF).
8. Page numbers in the grid, current page highlighted, jump on tap.

### Zoom
1. **Fit width** and **fit page** (the current page fits the view both ways), a **zoom menu** with
   presets (50, 75, 100, 150, 200, 300, 400, 600 %) and a **typed value** (10 to 800 % of fit width).
2. **Double-tap zoom** (Android finger tap, Windows double-click while the mouse pans, touch on
   Windows when it arrives as mouse). Setting: Off / Toggle fit width ↔ a level / Toggle fit width ↔
   fit page; the level (default 200 %) is a saved setting. The tap point stays under the finger.
3. **Smooth zoom and scroll**: zoom steps, fit buttons, page jumps and double-tap animate
   (ease-out, 220 ms; setting "Animate zoom" and "Fling"), driven by the shared page area's frame loop.
4. **Fling**: after a pan, the view keeps moving with friction (exponential decay, stops under
   20 px/s). Velocity comes from the last 100 ms of pan samples (`VelocityTracker`). Touching the
   page during a fling stops it. A setting turns it off.
5. **Pinch**: Android pinch already works (two fingers); it now also feeds the fling velocity for
   the pan part and stops any running animation when touched.
6. **Zoom remembered per notebook**: the relative zoom, the page, and the position inside that
   page are saved per notebook (in the local settings table, keyed by notebook id) when the
   notebook is closed, the app pauses, or every 5 seconds after a change, and restored on open.
   A setting ("Remember zoom") turns this off.
7. **Every zoom level and page size**: zoom limits are relative to fit width (35 % to 800 %); pages
   of different sizes and orientations share one column and are centred; fit page uses the
   page's own height; a page wider than the others still fits width.
8. **Windows shortcuts**: Ctrl+0 fit width, Ctrl+9 fit page, Ctrl+1 100 %, Ctrl+2 200 %,
   Ctrl+3 400 %, Ctrl+= / Ctrl+- zoom, Home / End first / last page, Page Up / Page Down,
   Ctrl+G go to page, Ctrl+Enter new page after the current one, Ctrl+Shift+G the pages grid,
   arrow keys scroll, Space / Shift+Space page down / up, Ctrl+Alt+Plus/Minus step zoom.

### Advanced area
Settings → "Pages and zoom": double-tap action and level, animate zoom, fling, remember zoom, default
page size (preset, orientation, custom) and the "scale writing" default for size changes.

### In-app explanation
A short help text in the Pages panel ("?" button) and in the zoom menu.

## What we leave for later, and why

- Horizontal paging mode and an infinite canvas: separate layout engine; not asked for in this batch.
- Page links and exporting selected pages: need export-dialog work; export is part C.
- A zoom window / magnifier for writing small: a separate input feature.
- Touch pinch on Windows: touch arrives as mouse there; needs a WM_POINTER/WM_TOUCH hook, which is pen-input territory.
- Tile caching for very high zoom: needs profiling on a device.

## Honest status

See `docs/progress-depth-pages.md` ("still shallow").
