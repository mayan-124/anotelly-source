# Eraser

## What the best apps offer
- Goodnotes: precision, standard and stroke erasers; size; "erase highlighter only"; auto-deselect.
- Notability / OneNote: whole-stroke and partial erasing, size choices.

## What we build
- Toolbar: **Stroke** (whole strokes) and **Point** (only what is under the circle) modes, a size button
  (slider 2–60 with S / M / L and a to-scale circle), and what to erase: **All**, **Pen only**,
  **Highlighter only**.
- **All** is the existing behaviour: pen, highlighter, converted text, and tape if "Erase tape" is on.
- **Pen only**: pen and brush strokes and converted text. **Highlighter only**: highlighter strokes.
  Neither filter touches tape.
- **Advanced**: erase tape; go back to the previous tool after erasing.
- Size is in screen units, so it looks the same at every zoom and page size.
- Mode, size, filter and both options are saved. One eraser drag is one undo step.
- The stylus eraser end and side button follow the same mode, size and filter.
- Windows keys: `E` eraser, `Shift+E` stroke/point, `Ctrl+Shift+E` next filter, `[` `]` size while the
  eraser is selected.

## Left for later
- Pressure- or speed-dependent size. "Erase all on page" (use the lasso).
- A size circle that follows a hovering pen (needs hover from the input code).

## What is still shallow
- Not run on an Android device.
- The size circle shows only while erasing, not on hover.
- The self-test does not click the eraser menus.

24 December 2026: Tape can be chosen under Advanced, alone or with others. "Clear from this page" already empties a page by kind.
