# Colour themes, quick ink and your own toolbar

Spec written before the code, 23 December 2026.

**What people say:** the loudest complaints about the leading apps' new toolbars are extra taps for colour and width, tools hidden
behind menus, and no way to arrange them (Goodnotes feedback forum; Samsung community, more than three preset colours).

**What we build**
1. Quick ink in the shelf: up to six colours and three widths of the pen in hand, one tap each. Hold one to change it. Pen and
   highlighter keep their own. When the shelf is short the widths go first, then the colours; the ink dot always stays.
2. Your own toolbar: choose which tools stand in the shelf and their order, from every tool the app has. The Pen cannot be
   removed. Hidden tools stay in Insert, More tools and action search. Reset goes back to the default.
3. Six colour themes: Desk, Slate, Forest, Rose, Indigo and Mono, each light and dark, with text contrast tested.

**Saved** per device. **Edge cases:** an unknown tool in a saved list is skipped; a list without the Pen gets it back.

## What is still shallow

- 24 December 2026: tools are dragged to another place in the bar, or out of it (with Undo); a finger holds first. Up to ten tools, pens of one type among them (ballpoint, pencil, marker, brush …), each with its own colour, width and picture. In the floating bar a tool stays in its group, icons or standing tools. The top bar's buttons cannot be changed.
- On phones quick colours are in the row under the page and the widths are left out.
- Themes change the app's colours only: the Windows title bar and the Android splash keep theirs. No theme of your own.
- Themes, tools, quick colours and folder colours are in the library backup since 24 December 2026; there is no way to share a theme by itself.
- Seen in rendered pictures on this PC, not yet on the tablet.
