# Tabs and side by side

Written 23 December 2026, before the code.

## What the best apps offer
Goodnotes: tabs and two documents in split view. Notability: note switcher and two notes side by side. OneNote: several windows.

## What we build
- Tabs across the top once two notebooks are open: switch, close, reorder, keep the place and zoom of each; Ctrl+Tab, Ctrl+W, Ctrl+1 to 9; remembered next time.
- Side by side: a second notebook (or another place in the same one) beside the page you write on, at any width, left or right, or above and below on a tall screen.
  It scrolls, zooms, follows links and shows pages sharply. Swap sides to write in the other one. Copy a page of it into your notebook.

## Left for later
Writing in both halves at once (the pen belongs to one page area), a second window, dragging ink across.

## Changed 24 December 2026 (owner's wish)
The tabs no longer stand over the toolbar. They are index tabs on the left edge of the notebook: coloured, upright, the open one of the page's own
paper. They stay in view while the page scrolls and move with its edge; the page gives them room when its margin is too narrow (phones). When the page
is larger than the window they draw back to a 12 dp strip and come out at the pointer or a tap. Right-click or hold: move up, move down, close, close
others. The pages below now look out at the right and the foot of the sheet instead of the left.

## What is still shallow

Written after building, 23 December 2026. Nothing below has been tried by hand on a tablet or in the running Windows app; it was checked by automated tests and pictures of the screens.

- Only one side can be written in at a time; "Write in this one" changes sides.
- Things cannot be dragged from one side to the other, only whole pages copied.
- Tabs are moved with the menu, not dragged. A pen stroke cannot begin on the strip while the page is zoomed in.
- Tabs are per device and are not shown in separate windows.
