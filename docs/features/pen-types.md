# Pen types: ballpoint, fountain pen and pen (fineliner / gel)

Status: see "Built" and "What is still shallow" at the end.

## The problem

Before this change the three writing pens differed only by their pressure range (ballpoint
60–100 % of the width, pen 15–100 %, fountain 20–100 %). At normal writing pressure they drew
the same even, solid line. Real pens look very different.

## What the best apps offer

Studied from their public behaviour, described in our own words. No code, presets, textures,
names or text are copied.

- **Goodnotes / Notability:** three vector pens. The fountain pen swells with pressure and is
  thinner when moving fast; the ballpoint is an even line with very little pressure response;
  the "brush pen" or felt pen is wide and smooth. No editor, no texture; ends are round.
- **Freenotes and similar tablet note apps:** fountain pen with a strong pressure swell and
  tapered ends; ballpoint with near-constant width; a per-pen "tip" and "sensitivity" slider.
- **Procreate / Krita (ink sets):** ink pens built from stamps or vector dabs with pressure,
  speed and direction responses, flow jitter, start and end taper by distance, and a flat or
  oval nib whose width depends on direction. Every response is editable.
- **What real pens do** (the reference that matters):
  - *Ballpoint*: a rolling ball. The line width barely changes; pressing harder lays more ink so
    the line is a little darker; the ball deposits a small blob when it first touches down; when
    moved very fast the ball skips and leaves short faint sections.
  - *Fountain pen*: a split, slightly flexible nib. Pressing spreads the tines (wider line);
    slow movement lets more ink flow (wider, darker); fast movement thins the line; the nib is
    a little wider across one direction than the other; ink pools where the nib rests at the
    start and end of a stroke; a quick flick at the end leaves a tapered tail; the ink density
    varies a little along the line.
  - *Fineliner / gel pen*: a round, rigid tip. Even, crisp line, round ends, almost no pressure
    effect, no pooling.

## What we build

### Approach: vector outline plus shading runs (not the stamp engine)

The pens are the main writing tools, so a page can hold thousands of their strokes. The stamp
engine rasterises every stroke into an image, which costs memory and time per stroke and
gives soft edges at extreme zoom. The vector outline stays crisp at every zoom, draws
thousands of strokes cheaply, exports as true vectors in PDF, and maps onto Jetpack Ink on
Android. Every effect asked for is expressed with the vector model:

- **Width along the stroke** (pressure, speed, nib direction, taper, pooling, start blob): a
  per-point width that the shared `StrokeOutline` turns into the filled outline.
- **Ink density** (darkening with pressure, flow variation, pooling, skips): the outline is
  filled translucent ("base") and a core run drawn on top along the centre carries the local
  ink density. The core is cut into short runs with flat ends (the existing `BrushMarks` run
  model the brush and pencil use), so every renderer that already draws brush and pencil
  marks (Windows screen, PNG, PDF, covers, previews, Android export) draws the new pens with
  no new drawing code.

### Three new pens, versioned

New brush ids, so strokes written with the old pens keep their exact look:

| Id | Name | Old id it replaces in the toolbar |
| --- | --- | --- |
| `ink.ballpoint` | Ballpoint | `ballpoint` |
| `ink.fountain` | Fountain pen | `fountain` |
| `ink.pen` | Pen | `pen` |

- The old ids stay in the catalogue and draw exactly as before. Only new strokes use the new
  ids. Saved pen settings (colour, width, opacity, colours, feel) move over to the new pen the
  first time the app starts with this change; favourites and the remembered pen that name an
  old id open the new pen.
- Each new stroke stores the preset **version** and the user's **Advanced changes** (stroke
  extension 3, `InkSpec`), like stamp presets. Later tuning of a preset adds a version; old
  strokes keep theirs. Changing Advanced settings never restyles what was written.
- An app that does not know `ink.*` (1.3.0 and older) draws these strokes as its plain pen and
  skips the extension. The notebook format version does not change (see the shallow list).

### The model (`core-ink` `InkPens`)

Per point, from the stored samples (positions, pressure, time):

- **Pressure → width**: from `widthMin` to 100 % of the width, after the device pressure curve
  and the stroke's feel (sensitivity, curve) as before.
- **Speed → width**: speed is measured in page units per second over a short time window
  (robust to duplicate timestamps), smoothed. Slow (below ~40 pt/s) swells by `slowSwell`;
  fast (above ~400 pt/s) thins by `speedThin`.
- **Nib direction**: width times `nibThin + (1 − nibThin)·|sin(direction − nibAngle)|`, so the
  line is fullest across the nib's broad side.
- **Ends**: each end looks at the pen's speed there. A slow, resting end pools (width up by
  `pooling`, density up); a fast, flicked end tapers (width down to `taper` over a few widths).
  Ballpoint: a start blob (width up by `startBlob` over the first width of travel, full density).
- **Density**: base alpha `baseAlpha`; core alpha rises with pressure by `darkening`, varies
  slowly along the stroke by `flowVariation` (smooth value noise over distance), rises in
  pools; ballpoint skips (`skip`): above a speed threshold, short sections (deterministic per
  stroke) lose their core so only a faint base shows.
- **Smooth**: the computed widths are lightly smoothed so speed noise never makes a ragged edge.
- **Deterministic**: noise is seeded from the stroke's pressure and timing data, which do not
  change when the stroke is moved, scaled or recoloured.
- **Live stroke**: while the pen is down the end effects of the *last* end (pool or taper) are
  not applied, because the stroke is not finished; they appear at pen-up. The start effects show
  at once.

### Presets (version 1, as shipped)

| | Ballpoint | Fountain pen | Pen |
| --- | --- | --- | --- |
| Default width | 1.2 pt | 2.4 pt | 1.6 pt |
| Width at zero pressure | 85 % | 35 % | 85 % |
| Slow swell / fast thinning | 0 / 6 % | 30 % / 25 % | 0 / 0 |
| Nib angle / thin side | round | 45° / 65 % | round |
| End taper (fast ends) | none | to 25 % | none |
| Pooling (slow ends) | 0 | 30 % | 0 |
| Start blob | 35 % | 0 | 0 |
| Ink body / darkening | 60 % / 45 % | 80 % / 15 % | 100 % / 0 |
| Flow variation | 4 % | 35 % | 0 |
| Skip when fast | 50 % | 0 | 0 |

Speeds: slow below 40 pt/s, fast above 600 pt/s; ballpoint skips start at 300 pt/s and peak
at 750 pt/s.

### Advanced page (per pen)

The pen settings panel's Advanced page gains an **Ink** section for the three pens, with a
sentence per control and the live preview stroke above it:

- Width response (width at zero pressure), Speed thinning, Slow swell
- Nib angle (0–180°) and Nib flex (how much thinner the nib's edge draws)
- End taper, Pooling, Start blob
- Darkening with pressure, Flow variation, Skipping when fast
- **Reset ink** (back to the preset), plus the existing pressure curve and tilt response.

Values are saved per pen with its other settings and stored with each new stroke.

### Android

Jetpack Ink 1.0 draws Android's live and on-screen strokes. Each pen becomes an Ink family:

- pressure size range, speed thinning (`SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND`),
  an elliptical tip turned to the nib angle (fountain), start blob / pooling by distance
  travelled, end taper by distance remaining, darkening by pressure (`OPACITY_MULTIPLIER`), and
  flow variation through Ink's noise node over distance.
- What Ink cannot do is listed exactly in "Platform differences" below. Android's PDF and PNG
  exports use the shared outline and runs, so they match Windows.

### Shortcuts (Windows)

Existing: `Ctrl+Shift+P` opens the pen settings (Advanced is one click); `[` / `]` change width;
the pen button can draw with the previous pen. New: `1` / `2` / `3` pick ballpoint / pen / fountain pen, and `Ctrl+Shift+R` resets the current pen's
Ink values to its preset.

### Tests

- `InkPensTest` (core-ink): ballpoint width stays within a narrow band; ballpoint darkens with
  pressure; start blob wider than the body; skips appear only when fast; fountain is wider when
  slow than fast, wider with pressure, wider across the nib than along it, pools at a slow end,
  tapers at a fast end; pen has an even width and no runs; determinism (same stroke → same
  output; moved stroke → same widths and alphas); live strokes skip end effects; params override
  presets; unknown versions fall back.
- Format: `InkSpec` round trip (stroke extension 3), unknown keys kept, damaged extension
  loses only the ink data.
- Settings: `PenConfig` ink params encode / decode / clamp; migration of old pen settings;
  favourites and current pen mapping.
- Render: a Windows test renders the same stroke with the old and the new three pens to PNG
  (`docs/images/pens/`) and checks measurable differences (width spread, alpha spread).

## Left for later, and why

- **Real skipped gaps with ragged ends** for the ballpoint: the skip is a faint section (base
  only), not a true gap; a true gap needs a split outline, which the shared renderers draw as one
  polygon.
- **Ink pooling as a darker rim (edge darkening)**: needs a second outline per stroke and a blend
  mode PDF does not offer.
- **Paper absorbency / feathering**, **ink colour shading** (two-tone inks), **nib wear**.
- **Speed measured in screen distance**: strokes store page units, so speed is in page units per
  second. At 200 % zoom the same hand speed is half the page speed and the fountain pen swells a
  little more. Fixing this needs the zoom stored with each stroke (a format change).

## Platform differences (exact)

**Since Android 1.6.0** the Android screen draws the shared model too (see
`docs/progress-brush-android.md`). The table below now applies only to the live stroke on
Android 8 and 9, or when front-buffered drawing is unavailable.

Windows draws the shared model exactly (screen, PNG, PDF, covers, previews). Android's PDF and
PNG exports use the same shared code, so they match Windows. Android's **screen** (live and
dry strokes) uses Jetpack Ink 1.0 families (`InkConversion.inkFamily`), which differ as follows:

| Effect | Windows (shared model) | Android screen (Jetpack Ink) |
| --- | --- | --- |
| Pressure width range, curve, sensitivity, tilt, Tip setting | exact | same formula (curve as a fitted Bézier, as before) |
| Speed swell / thinning | page units per second | brush sizes per second, converted at the pen's **default** width, so a much thicker or thinner pen reacts at other speeds |
| Nib direction (fountain) | width factor from the stroke direction | elliptical Ink tip turned to the nib angle: same idea, slightly different profile |
| Start | pools only if the pen starts slowly, tapers if it starts fast | always pools (Ink cannot see the start speed) |
| End | pools if the pen rests, tapers if flicked | always tapers (Ink cannot see the end speed) |
| Ballpoint start blob | wider and full density | wider and denser |
| Ink density | translucent body plus a 90 %-wide core (edges slightly lighter) | one opacity across the whole width |
| Darkening with pressure | per point | per point (opacity by pressure) |
| Flow variation | per stroke, seeded from the stroke | Ink's noise node, seeded per pen (the same pattern for every stroke) |
| Ballpoint skips | short faint sections at random places when very fast | the whole fast part fades evenly; no separate skips |
| Live stroke end effects | applied at pen-up | Ink applies taper while drawing (distance remaining) |

## Built (2026-12-08, Windows 1.4.0)

- Model: `BrushIds.INK_*`, `BrushIds.current`, `InkSpec` and stroke extension 3
  (`StrokeCodec.encodeInk` / `decodeInk`), `docs/note-format.md`.
- Shared look: `core-ink` `InkPens.kt` (`InkParam`, `InkPreset`, `InkPresets` with versions,
  `InkPens` widths, core runs, speed, noise); `StrokeWidths`, `StrokeOutline` and `BrushMarks`
  dispatch to it, so every renderer draws the new pens. Live strokes pass `live = true`.
- Settings: `PenConfig.inkParams` (saved, clamped, only differences from the preset),
  `PenConfig.migrate` and `AppSettings` migration of old pen settings, current pen and
  favourites; toolbar offers the ink pens.
- UI: the Advanced page's **Ink** section (12 controls with explanations, Reset ink, dot for
  changed values), a hint on the Basic page, `INK_PEN_HELP`.
- Windows: `1` / `2` / `3` pick ballpoint / pen / fountain pen; `Ctrl+Shift+R` resets the ink
  values; live strokes skip unfinished end effects; the self-test zoom step now draws the ink pens.
- Android: `InkConversion.inkFamily` (see the table above).
- Tests: `InkPensTest` (15 cases), `InkFormatTest`, `PenTypesRenderTest` (measured width and tone
  against the old pens; writes `docs/images/pens/` with `PEN_IMAGES` set). Images:
  `docs/images/pens/pens-before-after.png` and the close-ups `closeup-*-before/after.png`.

## What is still shallow (honest list)

- **Tuned by eye on synthetic strokes**, not with a real pen. Speed thresholds were chosen for
  writing at 100 % zoom; they are in page units, so at other zooms the same hand speed gives a
  different swell (see "Left for later").
- **Android was compiled and linted only**, not run on a device. The table above is what the
  code does by construction, not what was seen on a screen.
- **Ballpoint skips are faint sections, not true gaps**, and the skip and flow pattern of a
  partly erased stroke can shift slightly (the seed comes from the remaining points).
- **Pooling is wider and denser, not a darker rim**; no feathering, no paper absorbency.
- **The core shows its run joints** at high zoom on sharp bends (tiny darker wedges where two
  flat-ended runs overlap), the same as the brush and pencil strands.
- **An older app (1.3) drops the ink data on save** (stroke falls back to preset version 1 with
  no Advanced changes); the format version is deliberately not raised.
- **Advanced page not clicked through by the self-test**; its state changes are unit-tested.
- **Migration changes the stored width** of the old pens' settings so the medium-pressure line
  matches; a user who relied on the old pen's very thin light-pressure lines will notice the new
  pen is more even (that is the point of the change, but it is a visible change).
- **Hit-testing (eraser, lasso)** uses the outline widths, so a pooled end is slightly easier to
  hit; nothing else differs.
