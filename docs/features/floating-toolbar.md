# Floating toolbar

Spec written before the code, 23 December 2026, after a picture from the user: two light, rounded bars floating at the top of the page; actions left, pens and tools right; the page runs under them. We match the arrangement and the calm look with our own icons and pens.

## What we build
- **Left bar, actions:** back, pages, undo, redo, add page, layers (arrange), find, record, recordings, scan, web, AI, and + for everything else.
- **Right bar, tools:** who draws (finger or mouse), Beautify while writing (with "ON"), lasso, sticker, picture, text, shapes, then the pens standing up: pen, highlighter, eraser and the rest of the user's tools, the one in hand raised; quick colours; page number; More.
- The page fills the window and scrolls under the bars; its top can be pulled below them, so no paper is out of reach. A pen never draws through a bar.
- Bars that do not fit the window scroll sideways; under 900 dp (a tablet held upright, a phone) the tools bar moves to the foot of the page, near the thumb.
- **Choice:** Settings, Layout: Floating (new, the default) or Shelf (as before, on any side). Both keep every action, key and hint.

## What is still shallow
After the build, 23 December 2026:
- Drawn and tested without a window (four sizes, mouse and finger); seen in the real Windows app, not on a tablet. The self-test step that uses the mouse and pen on it has not run (Windows stopped taking simulated input that evening).
- While sound is recorded or played its bar stands under the toolbar (24 December 2026; before, it never came up).
- More pens can stand in the bar (Arrange the tools, More pens).
- When the AI panel is open beside a 1366 px window, both bars are full and scroll sideways.
- The bars cannot be moved to other sides; the shelf can.
- The notebook's title is shown only when there is room for it.

## Phones (25 December 2026)
Found on the user's phone: the bars lay on the page. Under 600 dp (either way up) the page now stands between the two bars; on tablets and PCs it still runs under them. Still shallow: seen only in offscreen pictures, not on a phone.
