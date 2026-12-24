# Visual redesign: Ink and marker

Written 23 December 2026, before the code. It replaces the colours in desk-shell.md 6, the sizes in design-system.md 2.1 and the
layout in home-shelf.md 1. Names of controls stay, so shortcuts, search and screen readers keep working.

## What was wrong

Brown on brown; five stacked rows of outlined pills before the first notebook; 11 and 13 sp text; shelf boards that read as
scrollbars; a heavy dark toolbar holding small pictures of tools in six different drawing styles.

## What good apps do

- Craft and Bear: quiet near-neutral ground, few colours, type and space carry the order.
- Goodnotes, Notability, Apple Notes: a sidebar for places on wide screens, content first, a light toolbar that recedes.
- Material 3: one filled main action per screen; navigation at the side on wide windows and compact on phones.

We copy no artwork, icons, layouts or text from them.

## The system

- **Colour.** Blue-black writing ink on white: ground `E9ECF3`, surface `FFFFFF`, sunken `F3F5F9`, line `DCE0EA`, ink `181D2F`,
  accent `2F3E9E`, marker `FFE477`. Seven themes: Ink (default), Slate, Forest, Rose, Violet, Mono, and Linen, which keeps the old
  warm look. Each has its own marker colour, and a night side.
- **Signature.** A highlighter stroke means "you are here": the chosen place in the library and the chosen group in Settings. It
  also joins the days of a streak. Nothing else uses it.
- **Type.** Display 28, title 22, section 17, body 14, caption 12. Two weights. Tool names stay 11.
- **Shape.** Paper 4, controls 10, panels 14, toolbar 18. Chips and pills are round.
- **Lines.** One hairline colour. No strong outlines around buttons at rest; the filled one is the main action.
- **Shadow.** Only things that float: toolbar, popovers, dialogs, books and the page.

## Screens

```
Library, 900 dp and wider               Library, narrower
+----------+--------------------------+  +----------------------+
| Anotelly | All notebooks   [search] |  | All notebooks   o o o|
| [ New  ] | [ continue | due | week ]|  | [search            ] |
| Quick .. | book book book book book |  | [ continue ]         |
| ==All==  | book book book book book |  | [ due ] [ week ]     |
| Recent   |                          |  | chips, folders       |
| Folders +|                          |  | book  book           |
| Tags     |                          |  | [Quick note] [ New ] |
| Settings |                          |  +----------------------+
+----------+--------------------------+
```

- Writing screen: light toolbar, plain top bar buttons, white paper. The tools are drawn as real objects (owner's request): a
  fountain pen and highlighter in their own ink, a sleeved eraser, a rope lasso, a set square, a typewriter key and so on. Each surface
  is one of a few materials (lacquer, gold, steel, rubber, glass, rope). Pens stand straight with the tip up; commands (undo, insert, more) stay line icons, so tools and commands differ.
- Colour (owner's request, 23 December): deep bands in the theme's ink frame the app (sidebar, phone header, writing top bar) with a
  marker-coloured button; places have coloured tiles; the Today cards are the notebook's own colour, coral and blue.
- Books: every cover but Label and Plain shows the first page; the artwork stands in front of the page's foot. A bound notebook with a page block, a spine groove and cloth. Four artworks (Hills, Arches, Leaves, Orbit) in twelve
  colours; a new notebook gets one by itself. First page, Band, Label, Dots, Stripes and Plain stay.
- Logo: the notebook with a highlighter stroke and the pen across it, drawn by the same code. It is also the app icon on both
  platforms; Windows had none before.
- Settings: the same side list as the library.
- Dialogs: one shape, one title style, one filled button for the action.

## Left for later

A typeface of our own (it means adding a font file, which needs the owner's yes), motion between screens.

## What is still shallow

- Seen in rendered pictures only: not on the tablet, and not in the running Windows app.
- Notebooks nobody chose a cover for change their look once with this version. Chosen colours and styles are kept.
- An older version of the app shows its own default cover for the four new artworks.
- The library's sidebar cannot be hidden or resized, and folders cannot be dragged in it.
- Some deeper dialogs (restore, picture editor, recognition) got the new colours and buttons but not a new layout.
- The highlighter sign for "you are here" is not used in the side panels of the writing screen, which keep tabs.
