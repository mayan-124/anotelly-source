# Device pressure settings

## What the best apps offer
- Procreate / Krita: a global pressure curve with a scratch area to try it. Goodnotes: sensitivity slider.

## What we build
- Android gets the settings Windows has: **pressure curve** (soft to firm, exponent 1/3–3) with graph, and
  **sensitivity** (pressure strength, 0–150 %) with a width preview and Reset.
- Both platforms get a **test area**: draw in it with the pen to see the line and the raw pressure, the
  pressure after the curve, and the highest raw value. Clear button. Nothing in it is saved.
- As on Windows, the settings change how every stroke is drawn (old ones too), because notebooks keep raw
  pressure. They apply to screen drawing, live ink and PDF/PNG export. Per-pen sensitivity multiplies on top.
- Saved on the device. Not an undo step.

## Left for later
- Smoothing on Android: it lives in the pen input code, which may not be changed.
- A multi-point editable curve; automatic calibration from the test area.
- Textured brushes ignore these settings on both platforms (they have their own curve).

## What is still shallow
- Not run on an Android device; the Windows test area was not tried with a real tablet and has no automated test.
- Android's non-engine pens approximate the curve with a Bezier.
- Textured brushes ignore the device settings (both platforms).
- Android has no smoothing setting.
- Android page covers made before a change keep the old widths until the notebook is saved again.
- Shared previews, lasso drags and flashcard faces draw without the device curve.
