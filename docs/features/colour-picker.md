# Colour picker

## What the best apps offer
- Goodnotes / Notability: preset grid, hex entry, saved custom colours.
- Procreate / Krita: HSV square and hue strip, RGB/HSV numbers, saved palettes, recent colours, eyedropper.

## What we build
- **Colours page** (default): the preset grid, saved colours, recent colours, eyedropper button.
- **Custom page** (advanced): saturation/brightness square, hue strip, H S B and R G B sliders.
- Both pages: old/new comparison, hex field (`#RRGGBB`, `RRGGBB`, `#RGB`), "Save colour".
- Saved colours: app-wide, up to 40, no duplicates, right-click or long-press removes. Recent: last 8.
- **Eyedropper**: a tool (toolbar, picker button, `I`). Tap or drag on the page, a swatch follows the
  pointer, lifting takes the colour and returns to the pen or highlighter. It reads ink, text, stickers,
  tape, pictures, custom paper and PDF pages. Ink gives the stroke's own colour (not blended with what is
  under it); pen ink wins over highlighter. Empty paper gives white.
- Windows: `I` eyedropper, `Esc` cancels it, `Ctrl+Shift+C` opens the picker; the pen's side button can be
  set to pick colour (Settings, Input).
- Colour choice is not an undo step. Saved colours, recent colours and each pen's colour are saved.

## Added 24 December 2026
- **Palettes with names:** nine ready ones (one easy to tell apart without red and green) and up to 40 of one's own: new, copy, rename, add and take out
  colours, delete with Undo, copy as text and make one from copied text. The palette in use is offered by lines, fills, text and the bucket; "Use for
  this pen" puts it in the pen's row and the toolbar's quick dots, with Undo.
- **Any colour in every tool:** each row of colours ends with a plus that opens the full picker. Colours used lately are shared.
- **Magnifier:** the eyedropper shows the page five times larger, as drawn, with a ring in the colour taken, its name and its value. It gives the colour back to
  the tool it came from, also shapes, stickers, tape and the bucket. Shapes, see-through fills and paper colours are read; between a sticker's pieces and beside
  the words of a text box it takes what is seen there.

## Left for later
- Colour harmonies.
- Opacity inside the picker (it is the pen's Concentration).

## What is still shallow
- Not run on an Android device (including the eyedropper with a stylus).
- No opacity in the picker. Palettes are in backups (all settings, tools and colours are, since 24 December 2026).
- The eyedropper gives an ink stroke's own colour, not the blended colour on screen.
- Between the letters of a word it takes the word's colour, not the paper; words with a colour of their own give the box's. Template lines and dark paper are not read; an unrendered PDF page reads as white.
- Stickers, tape and marks keep their own ready colours beside the plus; the laser has fixed ones.
- The side-button colour pick has no automated test and was not tried with a real tablet.
