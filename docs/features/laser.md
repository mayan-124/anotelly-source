# Laser pen

## What the best apps offer

- **Goodnotes / Notability presentation mode:** a laser pointer that shows a glowing dot, or a
  glowing trail that fades a moment after you stop. Colour choice. Nothing is written to the page.
- **OneNote and whiteboard apps:** a pointer that leaves no ink and does not enter undo; works
  with pen, mouse and touch.
- Some apps offer a dot-only pointer as well as a trail, and a choice of how long the trail stays.

## What we build

- A **Laser** tool in the toolbar (Windows shortcut `L`).
- Pressing and moving with the **pen or mouse on Windows**, or the **stylus or a finger on
  Android**, draws a glowing trail in the chosen colour and size. A finger points with the laser
  even when fingers normally pan; two fingers still pan and zoom.
- **Fade**: every part of the trail fades out the set time after it was drawn (default 1.5 s;
  choices 0.5, 1, 1.5, 2, 3, 5 s). While the pen rests, the dot under it stays lit.
- **Look**: a thin neon line, a white core with coloured edges and a soft glow, rounded into a
  smooth curve, with round ends and no large dot at the head.
- **Size** in screen dp (constant at every zoom): small 2.5, medium 3.5 (default), large 6.
- **Colours**: red, orange, yellow, green, blue, magenta.
- **Advanced**: dot only (no trail) or trail; fade time.
- The trail is kept in document coordinates, so it stays on the content it points at if the page
  is scrolled or zoomed while it fades.
- **Never saved, never in undo**: the trail lives in memory only, is not part of the notebook,
  exports or the edit history, and undo and redo ignore it.
- Settings are saved in the app's settings table.
- A one-line explanation in the toolbar.

## Left for later, and why

- **Dot while hovering** (a pointer that follows the pen or mouse without pressing): Windows sends
  hover through the pen input path, which may not be changed for this.
- **Pen-button shortcut** to switch to the laser temporarily.
- **Showing the laser on a second screen / presentation output**: the app has no presentation mode.

## Built (batch C)

- `core-ui` `Laser.kt` (`LaserState`, drawing), `Tool.Laser`, `ToolGestures` laser mode,
  `PageToolLayer` (draws it, animates the fade only while a trail shows, lets a finger point on
  Android), toolbar options with an Advanced menu, saved settings (`laser.*`).
- Windows: the pen hook and the mouse reach the laser through the shared tool gestures, like the
  other non-ink tools; `L` picks it.
- Tests: `LaserTest` (fading with a fake clock, held dot, dot mode, document coordinates, nothing
  written or undoable, nothing in the saved notebook, settings saved) and the Windows self-test
  step "laser" (mouse and synthetic pen, screenshot, nothing written, faded after 1.5 s).
  Screenshot: `docs/images/batch-c/laser.png`.

## What is still shallow

- **Android is compiled only.** Stylus and finger pointing go through the shared
  `PageToolLayer` gestures, which the JVM tests drive, but nothing ran on a device.
- **No dot while hovering**, no temporary laser on a pen button, no presentation output.
- **The fade is time-based per point**, so a very long slow trail fades from its start while you
  are still drawing it (as intended for a pointer), and a trail drawn while the app is busy may
  show a short gap.
- **Not shown in exports** (by design: it is never part of the page).
