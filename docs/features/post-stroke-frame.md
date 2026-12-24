# Post-stroke frame

Status: **fixed, 24 December 2026, in a simpler way than planned below; the app's own figures are still to be taken.** The plan further down stays as the record of the cause.

## What was built
- **A page picture is never changed.** `SettledPages.plan` compares the strokes the picture was made of with the strokes of now. New strokes on top are drawn over the picture. Where something was erased, moved, undone or put between, the picture is left out in that spot only and the strokes there are drawn. No change records, no tiles, and dragging a selection uses the picture too.
- **A new picture is made in slices of 4 ms**, after the page has rested for 400 ms, or while writing once 90 strokes lie on top. Never while the pen is down. Until a zoom's new picture is ready the earlier one is shown scaled.
- **A finished picture is told to be finished.** Compose copied a bitmap that could still change for every frame: 2.2 ms a page and 7.6 MB to the graphics card. Marked as unchangeable it costs 0.01 ms.
- Android: a stroke whose image was not ready used to be missing from the page's picture until the next edit. Such a picture is now thrown away and made again.

Found on the way, for the whole app:
- **The Windows canvas asked for 180 frames a second even when nothing happened.** It now sleeps 1.5 s after the last change and is woken by the pen, also by a pen that only hovers.
- **The toolbar was rebuilt on every edit and every scroll step.** Three causes: the list of actions was a new one each time, a page description was read at the top of the screen, and the colour scheme was created anew. In 160 scroll steps the bars are now rebuilt once.
- **What a page covers is not painted any more** (desk light, sheets, shadows: eight full-page layers), `DeskPaint.kt`.
- **Thumbnails** are drawn once, beside the interface, and kept (24 MB at most), `PageSketch.kt`.

- **Things come into view softly**: trays, sheets, the selection bar, menus, messages and screens fade in within 150 to 200 ms with a small slide (`Modifier.appear`). Only the picture moves, so they can be used at once. The app now also follows the system's wish for less motion (Windows: Animation effects; Android: Remove animations); before, nothing passed it on.

Whole app without a window (`WholeAppTest`, 400 strokes a page, 1440 x 900, painted by the processor, so only good for comparing), median ms a frame:

| | Before the last two | After |
|---|---|---|
| Scrolling | 19.3 | 7.9 |
| Writing | 13.2 | 7.5 |
| Erasing | 17.6 | 8.5 |
| Undo | 19.3 | 8.4 |
| Zooming | 25.2 | 15.0 |

The frame after a stroke, canvas only: 3 ms; 36 to 43 ms was measured in the app before.

**Still open:** the figures of the real app on the PC (`scripts/test.ps1 -Perf`) and on the tablet; the step "pen latency on a Dense page"; Android records a page picture in one go, not in slices; the side view of a second notebook still draws all its strokes.

## The problem

`scripts/test.ps1 -Perf` reports "frame after it": the frame drawn right after one stroke is added to a
page. After batch 2 it is 1.5 to 3 times slower than the baseline and over the 20 ms PC target.
Dense close time also rose.

## Cause, with evidence

### 1. Same machine, same notebooks, same session (PC, Dense and Huge, `gen;measure;clean`, median of 7 per cell)

"Frame after a stroke", ms:

| Build | Dense p1 | Dense p90 | Huge p1 | Huge p900 | Dense close |
|---|---|---|---|---|---|
| Baseline in `perf-baseline.md` (a15882a = parent of batch 2, recorded 15 Dec) | 15.87 | 18.49 | 12.17 | 8.79 | 99.7 ms |
| **17f08df** (batch 2), today | 38.3 | 38.0 | 24.1 | 24.0 | 160.5 ms |
| **17f08df with one switch: settled-page pictures never made** (`SettledPages.worthIt` returns false; nothing else) | **15.7** | **15.4** | **9.3** | **7.2** | **83.2 ms** |
| **a92692a** (batch 3 = HEAD code), today, run 1 | 52.7 | 40.6 | 24.4 | 24.2 | 228.7 ms |
| a92692a + counter (run 2) | 39.0 | 39.2 | n/a | n/a | 179.8 ms |
| Earlier runs recorded in `selection-power.md` (17f08df / a92692a) | 35.8, 36.2 / 35.0, 38.5 | | 22.7, 30.0 / 22.9, 26.0 | | 156 to 161 |

Reading it:
- The 17f08df row and the HEAD rows agree within the PC's run-to-run noise. **Batch 3 added nothing.**
  Noise on this PC is large (HEAD Dense p1 was 35.0, 35.2, 39.0 and 52.7 in four runs), so every figure
  below is a range, and the fix must be judged over several alternating runs (see "Measuring").
- Switching only the settled-page pictures off returns Dense to **15.7 / 15.4 ms, which is the recorded
  baseline (15.87 / 18.49)**, and Huge to 9.3 / 7.2 (baseline 12.17 / 8.79). That is an A/B on one
  variable, so the pictures are the cause, not a theory.
- **The parent itself was not re-run today.** The measuring suite (`core-perf`) first exists in 17f08df and
  uses batch-2 APIs (`StampMemory`, lazy pages), so it does not compile on a15882a; the baseline run was
  made with the same harness as uncommitted changes on a15882a (its header says so). The "pictures off"
  row stands in for the parent: it matches the recorded parent figures to within 0.2 ms on Dense p1.

### 2. Counter (HEAD + a stopwatch around the picture build; scratch only)

One Dense `measure` run (234 builds, `build/perf/poststroke-picprobe.txt`):

- Each trial's stroke, erase, undo and redo bumps `strokeRevision(page)`; **every** one is followed by a
  rebuild of that page's picture: revisions 48, 50, 51, 52, 53, 55, 57, ... 64 of the page, each a build.
- Each build draws **all ~400 strokes of the whole page** into a new 1162 x 1644 bitmap on the UI thread,
  inside the draw of that frame: **27.0 to 75.7 ms, median 33.3 ms** (28 to 41 ms in the stroke trials).
  The frame after a stroke is 38 to 39 ms. So the build **is** the frame, minus about 5 ms of ordinary drawing.
- The old path drew only the strokes in view (culled) straight to the screen: 15 ms.
- Builds #1 to #3 (revision 1, 43 to 50 ms) are the one-time pictures made when the page first settles.
  That one-time cost is fine; the problem is the repeat after every edit.

Mechanism (`SettledPages.kt`, `NotebookCanvas.kt` `drawPages`, Windows line 368 onward; Android has the same
logic at line 455 with `GraphicsLayer`): a picture is keyed by page, zoom **and `strokeRevision`**. Any edit
changes the revision, so `find` misses; the view is still, so `settled` is true; `worthIt` is true for a page with
60+ strokes; so the next frame allocates a new page-sized `ImageBitmap`, redraws every stroke into it
synchronously, and releases the old one.

### 3. Does it hit only the first stroke?

**Every edit**, not the first. The 234 builds above are consecutive edits on the same page. Writing a line
of text is one hitch per stroke (about 35 to 40 ms on Dense, 24 ms on Huge). Undo, redo, erase and every
stroke of the lasso and selection moves do the same.

### 4. Pen-down to ink-on-screen latency

**Not measured end to end, and I will not claim it unchanged.** What the evidence says:
- The stroke call itself is unchanged (0.4 to 0.7 ms). While a stroke is being drawn the page's revision
  does not change, so the picture is valid and live-ink frames are cheap. The cost lands in **the first
  frame after pen-up**: the finished stroke reaches the screen after 35 to 40 ms instead of 16 on Dense.
- Compose runs input and drawing on the UI thread, so a pen-down that arrives within that window (quick
  successive strokes, dotting an i, a short word) waits behind the rebuild: its first ink is delayed by up to the
  remaining part of the 35 to 40 ms. That is a plausible latency regression, **a bound, not a measurement**.
- A real measurement needs the pen path, and the existing way is the Windows self-test (synthetic pen,
  `CanvasProbe` records every page redraw). It moves the mouse for about 3.5 minutes, so **I did not run it; I need your
  go-ahead** (see "Questions"). No protected pen or input file needs to change, now or for the fix.

**Self-test run (owner approved, HEAD a92692a, 3 min 37 s, ALL PASSED):** live ink receive to drawn p50 4.1 ms,
p95 8.0 ms; three warm strokes p50 3.9 to 4.0, p95 6.0 to 7.1; stamp-latency table 2.5 to 4.3 ms median, 5.5 to 7.7 ms p95,
frame interval 5.5 to 6 ms. **This does not test the regression:** the self-test writes into a blank notebook (under 60
strokes, so no settled picture exists and no rebuild can happen) and it measures samples during a stroke, not the first
frame after pen-up. It only shows the live-ink path itself is healthy, as expected. To measure the real case, the
self-test needs a new step (write a stroke on a Dense page, then a second stroke 50 ms after pen-up, report receive to
drawn for the second stroke's first samples); that is a code change, so it is part of the fix, not done here.

### 5. Close time

Dense close: 99.7 ms (baseline), 160.5 (17f08df), 179.8 and 228.7 (HEAD), **83.2 with pictures off**. Huge
close is the same with or without pictures (133.7 against 144.5). So on Dense something in close depends on the
pictures, but **I have not located what** (candidates: close waits for the frame after the last edit; the cover
picture is made from a page whose picture is rebuilt). Treated as a second symptom to verify after the fix, not as
a claim that the fix repairs it.

## Why batch 2's measurement did not catch it

The number was measured and recorded, but never compared:
- The batch-2 raw data (`perf-data:windows-phase1`) already contains "frame after it 36.91 / 38.34 ms" for Dense,
  against 15.87 / 18.49 in the baseline.
- The summary table ("Writing: UI-thread time per edit") and the Phase 1 "edit unchanged" line compare only the
  edit **call** (stroke, erase, undo, redo: 0.3 to 0.6 ms), which really was unchanged. The frame-after column
  was left out, and the only written budget for writing is "edit call within noise of page 1".
- Batch 2 targeted scroll, zoom, open and heap, which all got better, and nothing failed. No test or budget row
  covered "what an edit costs the next frame", and `-Perf` prints figures without a pass/fail.
- The tablet's frame-after-edit (29 to 71 ms even in Phase 0) was never a budget either.

## The fix (best fix, not a patch)

Principle: **an edit must never trigger a full-page rebuild inside a frame.** Best note and drawing apps keep a
cached layer of the settled ink and update it in place: append what was drawn, redraw only the damaged part for
anything else.

1. **A change record per page** in `NotebookState`, next to `strokeRevision`: for each revision, what changed
   (stroke appended on top / stroke removed / stroke changed or reordered) and the page-unit bounds. Today
   `bump` only counts. (core-model; no format change, in memory only.)
2. **Appended stroke: draw it into the existing picture** (one stroke, about 0.3 to 0.5 ms), keep the picture,
   carry its revision forward. This is every normal writing stroke, so the common case costs almost nothing.
   Valid only when the new stroke is last in draw order and no hidden or preview state applies.
3. **Anything else (erase, undo of a stroke, delete, arrange, move, style change): dirty tiles.** The picture
   becomes a grid of tiles (about 512 px). An edit marks the tiles its old and new bounds touch. A dirty tile is
   drawn **live and clipped** (the old cheap path) until it is rebuilt, and rebuilt **at most one tile per frame,
   or when the page has been idle for about 250 ms, never in the frame that follows the edit**. Never a full page at once.
4. First settle of a page (opening, scrolling to it) may still build tile by tile under the same one-per-frame
   limit, so even that stops causing a 40 to 50 ms hitch.
5. Zoom keeps its current rules (stale scaled picture while pinching, rebuild once still).
6. Both platforms, one shared decision component in `core-ui` (`SettledPages` becomes tile aware and generic over the
   platform picture type, as it already is). Windows tiles are `ImageBitmap`s, Android's are `GraphicsLayer`s; the
   Android recorded-layer cost differs from a raster, so it is measured separately (below).

Rejected as patches: **a delay before rebuilding** (still a 35 ms hitch, just between strokes where the next
pen-down meets it); **turning pictures off after an edit** (loses the scroll gain, 61 to 12 ms p95, and rebuilds later
anyway); **rebuilding on a background thread** (Compose and Skia surfaces are not safe to draw from another thread
without a second copy of the ink, and it still needs steps 1 to 3 to know what changed).

Files: `core-model` `NotebookState.kt`, `core-ui` `SettledPages.kt`, Windows `canvas/NotebookCanvas.kt`, Android
`ui/NotebookCanvas.kt`, tests. **No protected file** (`Smoothing.kt`, `Input.kt`, `PenInputController`,
`CanvasTouchRouter`, `app-windows/.../input/`) is needed.

## Expected result

PC, same notebooks: frame after a stroke **no more than the "pictures off" figures: Dense 15.7 ms or better,
Huge 7 to 9 ms or better** (an appended stroke into a cached picture should in fact beat drawing 220 culled strokes),
undo / erase / redo the same, scroll and zoom unchanged from batch 2 (Dense scroll p95 12 to 13 ms, zoom 12 ms).
Dense close back near 83 ms: **to be verified, not promised**. Tablet: not predicted; see below.

## Risks

- **Pixel drift**: an incrementally built picture must equal a full rebuild. Highlighter and blend modes
  drawn onto a transparent picture, anti-aliasing at tile seams, stamp brushes (their own cache) and z-order
  (arrange to back must count as non-append) are the places it can differ. Covered by the pixel test below.
- **Memory**: tiles keep the same total pixels as one picture but need per-tile bookkeeping; the existing byte caps
  and `MemoryTrim` still apply and need tile-aware tests.
- **Undo history** and redo re-inserting a stroke in the middle must be classified as non-append.
- **Selection preview** and locked or hidden strokes already bypass the picture; they must keep doing so.
- Android: `GraphicsLayer` re-record cost per tile is unmeasured; if recording one tile is not cheap, the tile size
  or the idle delay changes.

## The test that fails if it regresses

Counter based, no timing, so it is not flaky:

1. `core-ui` jvmTest, **`SettledPagesEditTest`**: drive the cache through frames. A page with 400 strokes is settled.
   Append one stroke: the next frame builds **0 pictures and draws at most 1 stroke into the picture**. Erase a
   stroke: at most one tile rebuilt in that frame and the rest drawn from the picture. Assert the count of strokes
   drawn per frame, not milliseconds. Fails on today's code (one 400-stroke build).
2. Windows `app-windows` test (extends `InkPixelTest`): render Dense page, add a stroke, render the next frame through
   the real `drawPages`; assert **full-page builds in that frame = 0** and that the pixels equal a from-scratch render
   (tolerance 1/255). Also after erase, undo, redo and arrange-to-back.
3. `PerfSuite` gains an assertion line, not a failing test: the frame after an edit as a multiple of the same page's
   **idle frame** on the same run (a ratio cancels the PC's noise), printed by `-Perf` with a pass or fail flag.

## Self-test step: pen latency on a Dense page (part of the fix)

Owner decision: planned in. Built **before** the fix, so it runs on the unfixed code first and gives the "before" figure.

- **Where:** a new step in `app-windows/.../app/SelfTestSteps.kt`, next to `stampLatency`. It uses the existing synthetic
  pen and `pen.stats` latency counters. It changes no protected file (`app-windows/.../input/` stays untouched; the step only
  calls the same entry points the other steps use).
- **Setup:** generate a Dense-shaped page (400 strokes, as `PerfGenerator` Dense page 1), open it, wait until the page is settled
  (6 still frames and a picture exists), reset latency.
- **Sequence, repeated 10 times:** stroke A (about 40 samples), pen-up, wait a set gap, stroke B starting on the same page.
  Gaps 0 ms (immediately), 50 ms, 150 ms and 400 ms, so the window where B meets the rebuild of A is covered and the
  quiet case is the control.
- **Report** to `selftest-dense-latency.txt`: for each gap, receive-to-drawn p50 / p95 / max for stroke B's **first 5 samples**
  and for the whole stroke, plus A's pen-up to next-frame-drawn time. Also the count of picture builds in the run if a counter exists by
  then (the test in "The test that fails" step 2 provides it).
- **Pass rule:** the step passes if it runs and writes the file. The numbers are a measurement, not a gate, until you set a budget
  (suggested after the first run: B's first-sample p95 at gap 0 within 1.5 x the 400 ms gap).
- **Cost:** about 20 s of mouse movement added to the 3.5 minute self-test; ask before running, as for the rest of it.
- **Runs:** before the fix on a92692a, after the fix, and once with the one-line pictures-off switch in a scratch copy as the
  control. Same machine, nothing else running.
- **Done when:** the three figures sit side by side in this file and the "Not done" list below no longer lists latency.

## Measuring

- PC: five runs, alternating pre-fix (17f08df) and post-fix, Dense and Huge, nothing else running. Report median
  and range, because single runs here swing from 35 to 53 ms.
- **Tablet (the device that matters): the same frame, release build, Dense, realme Pad.**
  `.\scripts\perf-android.ps1 -Release -Commands "gen:dense;measure:dense;clean"` before the fix, then after it, three runs
  each, **plus a pictures-off control build** (the same one-line switch as on the PC) so the cause is proven there too
  and not assumed from the PC. Record: frame after a stroke (median, p95), and the stage split from `FrameMetrics`
  (UI thread draw recording against GPU commands) for that one frame, since Android builds a recorded layer, not a raster.
  Dense edit-frame figures already known: 29 to 71 ms in Phase 0 (Small to Old), so the tablet's target needs its own
  figure from this run. Also measure Dense close there. Same test notebook (generated, dummy ink), no screenshots.

## Budgets (not changed; your decision)

I did **not** edit `docs/perf-baseline.md`. My view:
- `selection-power.md` proposed an interim 40 ms (Dense) and 30 ms (Huge) for the frame after a stroke. I advise
  **against adopting it**: the pictures-off run shows 15.7 and 7 to 9 ms are achievable now, so loosening the budget
  would only record the regression.
- Instead I suggest adding **a written budget that did not exist: "frame after an edit on the PC: 20 ms for every
  notebook size, and no worse than 1.25 x the idle frame"**, and the tablet figure set after the first tablet run.
- Your call whether to keep 20 ms as the PC target as is.

## Not done / still unknown

- Pen-down to ink latency on a Dense page: the existing self-test ran but cannot show it (blank notebook); the new step above is planned, not built.
- Tablet figures (none taken here; the tablet was not used).
- Why Dense close halves with pictures off.
- Parent a15882a not re-run today (harness does not build there); the pictures-off run stands in.
- Destructive-edit tile invalidation, Android layer recording, and the per-run idle comparison are still planned.
