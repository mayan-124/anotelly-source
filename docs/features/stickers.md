# Stickers

## What the best apps offer

- A sticker library with categories, search, recent stickers and user-made stickers (from a
  lasso selection or an imported image).
- Place by tap (a default size) or by dragging a box (the sticker fills it).
- Resize, rotate, recolour and reorder after placing.

## What we build

- Twelve original vector stickers drawn as polygons in a unit box (`core-model` `Stickers.kt`),
  six colours.
- **Drag a box:** the sticker fills exactly the box dragged on screen, at every zoom level, with
  the pen, mouse, stylus or finger, in any drag direction. A drag along a line (one side under
  6 dp on screen) is widened to 6 dp so it stays visible.
- **Tap:** places a sticker 40 dp across on screen, centred on the tap, so it looks the same size
  at every zoom.
- Whether the input was a tap or a drag is decided on screen (movement under 6 dp), never from
  the box size in page units.
- Resize and rotate with the lasso. Placing is one undo step.

## Batch C fix: sticker bigger than the dragged box

Reproduced in the running Windows app with the real mouse and the synthetic pen
(`scripts/run-windows.ps1 -SelfTest -Only "sticker size"`).

- **Cause:** a drag under 10 page units on either side was treated as a tap and given the 28-unit
  default size. 10 page units is about 21 px at the fit zoom and about 52 px at 2.5x zoom, so
  small boxes, and at high zoom quite large ones (60 x 40 px), came out as a much bigger sticker
  (up to 147 x 147 px). Padding, aspect-ratio fitting and the screen-to-page mapping were checked
  and were correct: a box over the threshold was already filled exactly.
- **Fix:** the tap test is in screen px only; every drag fills its box. The tap size is in dp. The
  same threshold bug affected the Image tool's dragged box and is fixed the same way.
- **Tests:** `PlacementTest` (shared code, also used by Android) drags boxes of 12 to 200 px at
  four zoom levels and checks the stored box and the painted pixels. The Windows self-test step
  "sticker size" drags 16 x 16 to 160 x 110 px boxes with the real mouse and the synthetic pen at
  fit, zoomed-out and zoomed-in views, and checks the stored box and the red pixels captured from
  the screen. Before and after: `docs/images/batch-c/sticker-before-after.png`.

## What is still shallow

- No sticker categories, search, recents or user-made stickers.
- No sticker-specific settings (default tap size is fixed at 40 dp).
- A drag that crosses the page edge is not clipped to the page; the part outside is not drawn.
- Not run on an Android device; the shared gesture code is the same, but untested there.
