# Pen width

## What the best apps offer
- Goodnotes / Notability: a width slider with a numeric value and a stroke preview, plus a few quick sizes.
- Procreate / Krita: a size slider with typed exact values and user-set slider limits, so the useful range fills the track.

## What we build
- **Width button** in the toolbar for the pen and highlighter (shows the value). It opens a menu with a live
  preview stroke, the slider, − / +, a field for the exact value, and the slider's minimum and maximum.
- The same control is the Thickness row of the pen settings panel (with the panel's preview above it).
- **Advanced** (in the pen settings panel): the slider's own minimum and maximum, per pen, with reset. They
  only set what the slider spans; a typed value may lie anywhere in 0.3–40 pt.
- Exact values have two decimals; "," and "." both work; text that is not a number changes nothing.
- Saved per pen. Not an undo step (strokes already written never change).
- Windows keys: `[` `]` one step, `Shift+[` `Shift+]` five steps, `Ctrl+Shift+W` opens the width menu.

## Left for later
- User-editable quick-size dots (the toolbar's fixed dots stay).
- Showing the width at the page's current zoom beside the pen cursor.

## What is still shallow
- Not run on an Android device.
- The toolbar's fixed quick-size dots cannot be edited.
- The preview shows width against a sample stroke, not at the page's current zoom.
- The self-test does not drag the width slider.
