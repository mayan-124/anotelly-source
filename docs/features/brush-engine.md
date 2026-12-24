# Stamp brushes (brush engine, part 1: shared engine and Windows)

Status: see "Built" and "What is still shallow" at the end. Background and measurements from
the prototype: `docs/brush-engine-spike.md`.

## What the best apps offer

Studied from their public behaviour and documentation, described in our own words. Nothing is
copied: no code, presets, tip images, textures, names or text.

- **Procreate (Brush Studio):** a brush is a *shape* (the tip image stamped along the path) plus
  a *grain* (a texture inside the tip). Every stamp's size, opacity, rotation, scatter and
  count follow pressure, speed and tilt through editable curves. Grain can move with the stroke
  or stay fixed to the canvas, with its own scale and zoom behaviour. Stroke taper at both
  ends, stabilisation, a live drawing pad to try the brush, and a brush library where any
  brush can be duplicated, renamed, reset to its original or deleted. Brushes are pixel based
  (painted onto the layer), so changing a brush never changes what was painted.
- **Krita:** several brush engines (pixel, smudge, sketch, particle); every parameter has a
  sensor curve (pressure, speed, tilt, rotation, distance, time, random); textures with their
  own scale, brightness and blend; presets are saved, a changed preset shows as "dirty" and can
  be reloaded (reset) or overwritten, and saved as a new preset. Large brushes use mipmapped
  tips so they stay sharp.
- **Notability / Goodnotes / OneNote:** vector ink with a small fixed set of pens; at most a
  textured pencil whose texture is tied to the page. Old notes always keep their look because
  pens are fixed. No brush editor.
- **Freenotes and similar note apps:** a few texture brushes (pencil, crayon, watercolour) on
  top of vector notes; per-brush size, opacity and sometimes a stability slider.

What a note app must add on top of a painting app: strokes stay editable objects (erase part of
a stroke, lasso, move, scale, recolour, undo), the look is identical at every zoom and in every
export, and a note written years ago looks the same after the app's presets are tuned.

## What we build (part 1)

### Engine (core-ink, shared by Android and Windows)

- **Stamp strokes, not pixels.** A stamp stroke stores its pen samples (as every stroke does)
  plus its preset. Dabs are re-placed from the samples whenever the stroke is drawn, so it can
  be erased in part, moved, scaled, rotated, recoloured, undone and exported at any resolution.
- **Dab placement** (`DabEmitter`): spacing as a fraction of the current dab size (floor
  0.05 pt), size / flow / scatter dynamics on pressure, speed and tilt, size, flow and angle
  jitter, follow-direction tips, tilt flattening, per-stroke deterministic randomness.
- **Deterministic per stroke.** The random seed is taken from the stroke id when the stroke is
  made and stored with it, so moving a stroke (which gives it a new id) keeps its exact look.
  Partly erased strokes keep the exact dabs of the parts that remain: each piece stores the
  emitter state where it starts (random state, distance to the next dab, smoothed speed and
  direction).
- **Paper grain fixed to the page, multi-octave by zoom.** Four octaves of tileable noise (cell
  sizes S, S/2, S/4, S/8). An octave is used only when its cells are at least about 1.5 px on
  screen; below that it is replaced by its average and faded in smoothly as you zoom, so the
  grain is fine paper tooth at 800 % and does not shimmer when zoomed out. Moving or scaling a
  stroke with the lasso moves its grain with it (a per-stroke grain frame), so the stroke looks
  the same after the move.
- **Tip masks with mip levels** (32 to 512 px, made lazily from the same procedural shape). Each
  dab uses the smallest level at least as wide as the dab on screen, so big dabs at high zoom
  stay sharp and small dabs do not alias.
- **Coverage model** (`DabRaster`): one stroke builds up coverage `c += a·(1 − c)`, then is
  drawn in one colour at the preset's opacity cap times the pen's concentration. Overlapping
  strokes build up like real media.
- **Presets are versioned.** Every built-in preset that ever shipped is kept in code under its
  version. A stroke stores the preset name, the base version and only the values that differ
  from that base (the user's own edits). Changing a built-in preset later adds a new version;
  old strokes keep drawing with their version. Unknown parameter keys from newer apps are
  skipped; an unknown newer version falls back to the newest version this app knows.

### Brushes (six original presets)

New brush ids, separate from the existing vector `brush` and `pencil` (which keep their look):

| Id | Name | Character |
| --- | --- | --- |
| `stamp.round` | Round brush | Soft round tip; size and opacity follow pressure; thins when fast. |
| `stamp.pencil` | Graphite pencil | Fine speckled point; pressure darkens and fills the tooth; tilt shades wide and light. |
| `stamp.chalk` | Chalk | Broken tip skipping over the grain; scatter grows with speed. |
| `stamp.paint` | Flat paint | Bristle tip that turns with the stroke; bristles run dry at different times. |
| `stamp.airbrush` | Soft airbrush | Very soft wide tip with low flow that builds up where you linger, plus a fine spray. |
| `stamp.inkwash` | Ink wash | Wet, irregular blots with pigment pooling at their edge and granulation in the paper. |

### Note format

- Stroke extension tag 2 (stamp): preset name, base version, seed, grain frame, piece start
  state, changed parameters. See `docs/note-format.md`.
- A notebook that contains a stamp stroke is written as format version 3, so the 1.2 app
  (format 2) refuses it instead of loading it, drawing the stamps as pens and losing their
  preset data on its next save. Notebooks without stamp strokes stay version 2 and still open in
  1.2. Migration 2 → 3 needs no data change.

### Windows

- **Live stroke** on the shared CPU raster (as in the spike's route A): only new dabs are
  stamped each frame, the dirty rectangle is copied into a raster surface, finished strokes
  hand their pixels to the dry layer (no re-render and no flicker on pen-up). Pen (Windows Ink
  and Wintab) and mouse both draw. The predicted tail is drawn from a throw-away copy of the
  emitter and never enters the stroke's coverage.
- **Dry strokes:** each stamp stroke is rasterised on background threads into an image for the
  visible part of the page, at the zoom rounded up to the next √2 step (drawn scaled down by at
  most √2). After zooming or scrolling the old image is shown scaled until the new one is ready.
- **Everything that draws strokes draws stamps:** page redraw at every zoom, undo and redo,
  stroke and partial erase, lasso move / scale / rotate / recolour preview and result, PNG
  export, PDF export (as an image of each stamp stroke at 300 dpi with transparency) and library
  covers. Exports use the same rasteriser, so they match the screen.
- **Pen picker:** the six brushes appear in the pen row (Windows only in part 1; Android shows
  only the pens it can draw).
- **Advanced page per stamp brush:** size, spacing, flow, opacity cap, scatter, grain strength
  and cell size, tip shape, and the pressure, speed and tilt responses of size, flow and
  scatter, plus the pressure curve, with a live preview stroke drawn by the real engine.
  Duplicate, rename and reset the preset; delete a duplicate. Settings are saved and restored.
- **Shortcuts:** `B` / `Shift+B` next / previous brush, `[` `]` size (existing),
  `Ctrl+Shift+P` brush settings (existing), `Ctrl+Shift+D` duplicate the current preset.
- **Pen button:** a new side-button choice "draw with the previous pen" (hold the button to
  switch between, for example, a pencil and an eraser-free shading brush), next to the existing
  "side button erases".
- **In-app explanation:** a short text on the Advanced page and in the picker's tooltip.

### Tests

Preset determinism (same seed → same dabs; seed from id; moved strokes keep their dabs; erased
pieces keep their dabs), zoom independence (coverage per page area stays within a tolerance from
100 % to 800 %, grain detail grows instead of blurring), round trip of stroke data (codec,
format version 3 promotion, older-version fallback), preset versioning, export pixel checks
(PNG and screen rasteriser agree; PDF contains the stamp image), and a Windows self-test step
that draws each brush with the synthetic pen. Per-frame cost and latency on the real canvas go
into `docs/latency.md`.

## Left for later, and why

- **Android drawing.** Part 2: the live stroke through `CanvasFrontBufferedRenderer` and the
  dry renderer. Until then Android does not offer stamp brushes and draws stamp strokes from
  Windows as plain pen lines (its drawing code is unchanged in this part).
- **Smudge, wet mixing, colour dynamics, dual tips, imported tip images.** Each needs a
  different raster model (reading the page under the brush, per-dab colour); the coverage model
  here is one colour per stroke.
- **Editable response curves** (multi-point graphs) instead of one strength per input: the UI
  and the format would need curve data; the strength model covers the common cases.
- **Stroke taper by distance** for stamp brushes: pressure already shapes the ends with a pen;
  a distance taper needs the stroke length before the stroke ends (live).
- **GPU dab renderer.** Only needed if large soft brushes at high zoom measure too slow.
- **Eraser by brush** (erasing with a stamp tip): the eraser removes stroke parts, not pixels.
- **Sharing presets between devices** (export / import of a preset file).

## Built (part 1, 2026-12-08, Windows 1.3.0)

- Engine (`core-ink` `stamp/`): `StampPreset.kt` (presets, stable parameter keys, versioned
  registry), `DabEmitter.kt` (placement, resumable state, seed from the stroke id),
  `TipMasks.kt` (six procedural tips with mip levels 16–512 px, multi-octave page grain),
  `DabRaster.kt` (coverage raster with streaks, grain frames), `StampStrokes.kt` (a model
  stroke to dabs, exact bounds, region rasters, pieces); `StampVariants.kt` (the user's presets).
- Model (`core-model`): `StampSpec`, stroke extension 2, format 3 only for notebooks with stamp
  strokes, migration 2 → 3, lasso frames, lasso and eraser pieces that keep their dabs.
- Windows: `canvas/StampRender.kt` (dry image cache with background rendering, live wet layer,
  shared-UI painter), live drawing in `CanvasInk`, stamp strokes in `NotebookCanvas`,
  `PageImages` (PNG, covers) and `Exporter` (PDF), Brushes chip and menu, settings panel pages
  (`core-ui` `StampSettings.kt`), keys, the pen-button option.
- Tests: `StampEngineTest`, `StampStrokesTest`, `StampConfigTest` (core-ink), `StampFormatTest`
  (core-model), archive version-3 round trip (core-storage), `StampToolsTest` (core-ui),
  `StampRenderTest` and the side-button case in `CanvasInkTest` (Windows), and the self-test
  steps "stamp brushes" and "stamp latency". Latency: `docs/latency.md`. Report:
  `docs/progress-brush-windows.md`.

Every item of the definition of done, and where it stands:

| Item | State |
| --- | --- |
| Sensible defaults | Six tuned presets; Brushes chip shows the one in use. |
| Advanced settings | Advanced page with every preset parameter. |
| Edge cases | Damaged or unknown preset data, newer versions, tiny and huge dabs, zoom extremes, partial erase, lasso cuts and transforms, page edges, huge strokes (clipped or capped rasters). See the shallow list for what is not handled. |
| Undo and redo | Stamp strokes are ordinary strokes in the log; checked by the self-test. |
| Saved settings | Presets, duplicates and the side-button option are saved. |
| Every zoom level and page size | Dabs and grain in page units; zoom-bucketed re-render; grain octaves by zoom; tone test from far out to 800 %. |
| Same on Android and Windows | **Not yet**: Android drawing is part 2 (see below). The engine is shared code. |
| Keyboard and pen-button shortcuts | `B`, `Shift+B`, `Ctrl+Shift+D`, `Ctrl+Shift+P`, `[`, `]`; side button "draw with the previous pen". |
| Tests | Listed above. |
| In-app explanation | Text on both settings pages and in the Brushes menu. |

## Built (part 2, 2026-12-09, Android 1.6.0)

Android draws the stamp brushes and ink pens with the shared engine. Not yet run on a device.
Details, differences from Windows and the Android "still shallow" list:
`docs/progress-brush-android.md`. The "Android does not draw stamp brushes" points below
describe part 1.

## What is still shallow (honest list)

- **Android does not draw stamp brushes yet** (part 2). It does not offer them, and a notebook
  made on Windows shows its stamp strokes on Android as plain pressure-sensitive lines (core-ink's
  fallback definitions for the `stamp.*` ids; before this change they would have drawn as the
  pen). Android reads and keeps their preset data, so they come back as stamps on Windows.
  "Same behaviour on Android and Windows" is therefore **not met** in part 1.
- **No real pen was used.** Everything was drawn with the synthetic Windows Ink pen and the
  mouse. Wintab tablets go through the same canvas code but were not exercised (they cannot be
  injected). Tilt arrives in the synthetic pen events, but whether the pencil's tilt shading
  shows on screen was checked only in the offscreen showcase, not through the window.
- **Latency is app-side only** (`docs/latency.md`); no camera measurement. About 1 ms of extra
  app-side latency per frame against vector ink.
- **Predicted tail**: drawn from a copy of the emitter over the wet layer, so where it overlaps
  the stroke it looks slightly darker for that frame (it is never stored).
- **Changing zoom during a stroke**: the live layer keeps the resolution of pen-down; it is drawn
  scaled until pen-up. Resizing the window during a stroke is not handled (the layer is sized at
  pen-down).
- **Dry images**: one image per stroke near the view, rebuilt on background threads after a zoom
  or a long scroll, so strokes can look soft (scaled) for a moment and very large strokes at high
  zoom render only near the view. Memory is capped at about 160 MB of images; past that, images of
  strokes not on screen are dropped and rebuilt when needed.
- **Pen-up with stability or beautify on** changes the stored points, so the stroke is
  re-rendered at pen-up (a small change against the live look is possible). With both off the
  live pixels are kept exactly (tested).
- **Eraser and lasso hit-testing** use the stroke's centre line and width, not its dabs: the outer
  speckle of a scattered chalk stroke or the wide side of a tilted pencil can be outside what the
  eraser "touches". `Stroke.bounds()` is a generous estimate for stamp strokes.
- **Looks tuned by eye on one screen.** The pencil's tilt shading is subtle (about 1.7× wider);
  ink-wash dabs show faint rings at high zoom; the airbrush's droplets are only visible close up;
  at 800 % the pencil's tooth is crisper than in the spike but still partly soft mottling (the
  tip's speckle averages out over overlapping dabs).
- **Responses are one strength per input**, not editable curves; no stroke taper by distance;
  no colour dynamics, smudge, wet mixing, dual tips, blend modes or imported tips.
- **Presets stay on the device**: no export, import or sync of the user's presets. Favourite pens
  store a stamp brush's id, colour, width and opacity, but not which of its presets was selected.
- **A preset's built-in version** is fixed at 1 for all six (nothing shipped before); the version
  mechanism is tested with a test registry, not with a real second version.
- **Settings panel**: the self-test opens both pages and screenshots them, and sets values through
  the app state; sliders, Duplicate, Rename and Delete were not clicked by the self-test (their
  state changes are unit-tested).
- **Cross-platform pixel identity** relies on the same Kotlin code on both platforms; JVM and
  Android `sin`/`cos`/`exp` may differ in the last bit, so pixels may differ by a level or two.
  Not measured (no Android renderer yet).
