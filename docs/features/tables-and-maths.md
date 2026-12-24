# Tables and maths

Written 23 December 2026, before the code.

## What the best apps offer
OneNote: tables with typing and ink, sums from ink, equation solving and graphs. Goodnotes: handwritten maths with mistakes shown.
Notability: simple tables. Samsung Notes: tables with text styles.

## What we build
**Tables.** An element that holds typing, with the pen writing over it as on paper. Insert with a size picker. A grid editor: add, move and
delete rows and columns, column widths by content, header row and column, banded rows, alignment per column, line colour. Sort by a column,
paste and copy as spreadsheet cells, import and export CSV. Formulas: `=A1+B2*3`, `SUM`, `AVERAGE`, `MIN`, `MAX`, `COUNT`, ranges, and a clear
error in the cell. Tables resize, turn, group, lock, copy, undo and export like every other element.

**Maths helper.** One box takes typing or selected handwriting. It shows the value (with an exact fraction), solves equations in one unknown
with each step written out, solves systems of straight-line equations, expands, factors out roots and differentiates. Everything it reads from ink can be corrected first.

**Graphs.** Up to six functions in their own colours, sliders for letters such as `a` and `b`, zoom and pan, zeros, peaks, dips and crossings
marked with their values. Insert into the page as a sharp drawing; open it again to change it.

## How it is stored
Element kinds `table` and `graph`, their data as JSON in the element's `text`, so an older app keeps them unharmed and only cannot draw them.

## Left for later
Fractions and roots laid out as in print, integrals, trigonometric identities, 3D graphs, merged cells.

## What is still shallow

Written after building, 23 December 2026. Nothing below has been tried by hand on a tablet or in the running Windows app; it was checked by automated tests and pictures of the screens.

- Tables: no merged cells, no handwriting inside a cell that moves with it, no cell formats such as currency. Typing happens in the table window, not on the page.
- Maths: solves arithmetic, equations with one unknown up to degree two exactly (others by search for real solutions), and systems of linear equations. No integrals, limits or matrices.
- Handwritten sums go through the ordinary handwriting reader, which was not made for maths. Fractions, powers and roots are often read wrongly; the reading is always shown for correction.
- Graphs: y = f(x) only; no inequalities, polar or parametric curves.
