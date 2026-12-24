# Desk shell (phase UI-D1: shell and shelf)

Spec written before the code, 2026-12-12, branch `ui-redesign`. Design reference: the "Anotelly redesign
concepts" canvas (https://claude.ai/artifact/UpTR9yAaYsihPEguURMQ8q), artboards Main (writing),
Night and Portrait, read from the link; the local export is in `docs/images/desk-mockups/`.
Prompt: `docs/desk-shell-prompt.md`. Code: `core-ui/.../shell/Desk*.kt`.

The desk only changes what is around the page and how the page is painted. It does not touch pen
input, smoothing, palm rejection or canvas input routing. Nothing animates while the pen is down.

## 1. What the best apps offer

Goodnotes, Notability, Freenotes: a paper page on a calm background, a slim top bar, one tool bar that
can sit on more than one edge, a tray that opens from the tool. Procreate: handedness and a hide-all
mode. OneNote: tabs at the side for places in the notebook. We copy no code, art or text; the tool
artwork is drawn by our own code from our own design.

## 2. Settings

Desk is the only layout on Android and Windows. Set the shelf position and handedness in Settings.

## 3. Layout

- **Desk:** a warm desk colour with soft light from above, fading to the flat colour at the edges of the
  page area so the page area and the bars around it are one surface. Each page is a warm paper sheet with a
  red margin line (lined paper), two sheets stacked behind it and a soft shadow. Painted by the canvas,
  under the pages, identically on Android and Windows.
- **Top bar:** Back, title, Find (PDF notebooks), Pages, Share, More. Round buttons on the desk, the same
  discs as the shelf's. Undo and Redo are in the shelf; they appear here only when the shelf drops them for
  lack of room. Narrow windows put the title on its own row.
- **Tool shelf** (warm graphite in light mode, deep warm dark in dark mode), a rounded ledge with a soft
  shadow, 6 dp in from the window edges: Undo, Redo, input toggle | Pen, Highlighter, Eraser, Lasso,
  Shapes, Text (plus Select text in a PDF), each drawn as the object with its name; the selected tool is
  raised | Insert, More tools | ink dot with width | page chip | zoom chip | Focus.
- **Tool labels:** every tool has its own space for its name, apart from its picture: at the far side from
  the page on Top and Bottom (above the tools on Top, under them on Bottom), under each tool on Left and
  Right. No band crosses the tools.
- **Bookmark tabs:** one tab per real bookmark, attached to the current page's right edge, with the page's
  corner radius and shadow. When the page reaches past the page area they stay in a column at its right, so
  they never cover paper. No tabs and no column when there are none. A tab reads "p2 Exam", or "Page 2" for
  a bookmark without a title of its own. A tab jumps to its page.
- **Page chip:** "3 / 12" everywhere in the Desk (its spoken name is "Page 3 of 12").
- **Trays:** placed next to their tool with a notch pointing at it, inside the page area, so never over
  the shelf. Pen, Highlighter, Eraser and Lasso (section 11), and Shapes, Text, Insert and More tools
  (section 12) have Desk trays; only Select text still uses the plain popover.

## 4. The dock-edge model

`ShelfEdge` = Top, Bottom, Left, Right. One layout takes the edge; horizontal edges lay tools in a row,
vertical edges in a column. No dragging: the shelf never floats over the page.

- **Where to set it:** `Settings > Layout > Tool shelf position`; More > View (Desk only); action
  search ("Shelf at the top/bottom/left/right").
- **Defaults:** Left on Windows, Top on Android tablets (smaller side 600 dp or more), Bottom on phones.
  Left-handed mirrors Left and Right, both the default and a saved choice.
- **Art:** tips point toward the page: up on Bottom, down on Top, right on Left, left on Right.
- **Top:** when the window is wide enough the top bar and shelf share one row, so no page height is lost.
- **Fitting:** pure function `DeskLayout.of(width, height, edge, finger, tools)`:
  chips are in the shelf on a horizontal edge when they fit, else in a status row under the page (always
  for Left and Right). When the shelf still does not fit, its Undo and Redo move to the top bar, and after
  that the shelf scrolls. Tool targets are at least 48 dp for a finger (40 dp for a mouse in a short column).
- **Insets:** system bars, the cut-out and the system gesture zone on the shelf's own side, outside its
  6 dp margin.

## 5. State saved per device

In the device's setting table: `ui.shellStyle` (`strip` or `desk`), `ui.shelfEdge` (absent until the
user chooses, so the device default applies). `ui.leftHanded` swaps a saved Left or Right. These are
settings, not notebook edits, so they are not in undo history.

## 6. One look

`DeskTokens.kt` holds every Desk colour (desk, paper, shelf, chip, bar; light and dark), the radius scale
(paper 6, panels 12, shelf 20, buttons round) and the artwork colours. Icons use the design system's one
stroke weight and shadows its one soft shadow (`softShadow`), the page's included. In the Desk the same
tokens colour the popovers, menus, sheets and dialogs (a skin only; their layouts are UI-D2).

## 7. Dark mode and narrow windows

Dark: night desk colours, the warm dark shelf and **light paper by default**, as in the other layouts, so
black ink stays readable. Settings > Dark paper in dark mode turns the paper dark; ink is not recoloured.
Portrait and compact: status row under the page for the chips, title on its own row under 480 dp.

## 8. Also in this phase

The text box size chip shows one decimal at most ("8.3 pt", not "8.2875 pt").

## 9. Left for later

- Tray restyling, the full pen tray, Insert and More tools content (UI-D2).
- More menu groups, selection bar, sheets, library, share and settings screens (UI-D3).
- Windows menu bar, side panel, hover previews, keyboard chord for the shelf position (UI-D4).
- Stylus button action and pen-halo radial (need approval: pen input).
- Fraunces title font (no new font files without asking).

## 10. Still shallow

After UI-D1b:

- **Black ink is hard to see on dark paper** (a setting, off by default). Ink is not recoloured.
- The dark-mode screenshots in `docs/images/desk-d1b/` show dark paper, from before light paper became the default.
- The paper tint and margin line are screen only; exports are unchanged. A PDF page covers the paper, so PDF
  notebooks show neither. The margin line is drawn on lined paper only.
- Shapes, Text, Insert and More tools popovers, and the menus, sheets and dialogs, have the Desk colours,
  radius and shadow only. Their layouts come later (UI-D2b, UI-D3).
- Tool names are 11 sp in a fixed space. A large system font scale would crowd them; not tried.
- Bookmark tabs follow the page's right edge but stay at one height while the page scrolls.
- Open bug from UI-D1, not reproduced or re-tested here: a tray once opened far from a side shelf on the tablet
  after switching from Left to Right.
- The system gesture zone was not tried on a device with gesture navigation. Left-handed mirroring and
  phone-sized windows are covered by unit tests only. Pen latency with the desk painting was not measured.
- No keyboard shortcut of its own for the shelf position (it is in the action search).
- Compared with the mockups: tools stay inside the shelf instead of standing over the page; no display font
  for the title; the shelf is a little warmer (deep warm dark at night, not the cool near-black); chips and
  buttons are all 40 dp; page and zoom chips move to a status row when the shelf is vertical or narrow.

## 11. Trays (UI-D2a): Pen, Highlighter, Eraser, Lasso

Design: `docs/images/desk-mockups/Pens.dc.html` and `Trays.dc.html`. Code: `shell/DeskTrays.kt`.

- **Best apps:** Goodnotes, Notability and Freenotes open a small panel at the tool with the pen types, width
  and colours; Procreate keeps deep brush settings one step further. We do the same, in our own layout.
- **Chrome:** the shelf's radius and soft shadow, desk colours, a notch pointing at the tool. One tray at a
  time. Esc closes one layer (the type list first, then the tray). 440 dp wide with a mouse, 468 dp for a
  finger, less when the page area is smaller; it scrolls when the window is short, with a soft fade at the
  foot while there is more below.
- **Pen:** a strip of 6 recent types (starred first) and "All 13 types", Width (typed value, slider),
  Opacity (typed value, slider), a live stroke preview with the favourite star beside it (saved favourites in
  a row under it), 8 colours and "More colours", "More options". About 500 dp tall with a mouse. "All 13 types" shows every type in a grid inside the tray; "Star and edit pens" there opens
  the existing All pens sheet.
- **Highlighter:** colour, Size (Fine, Normal, Wide), Width, Opacity (with quick stops), preview, More options.
- **Eraser:** Mode (Stroke, Point), Size, Removes, Advanced (Erase tape, Go back after erasing).
- **Lasso:** When you draw a loop: New, Add, Remove, with one line of help.
- **Targets:** sliders are 48 dp tall; finger controls are 48 dp.
- **State:** the same tool state and saved settings as before; nothing new is stored. Undo and redo do not
  apply to tool settings.
- **Ink chip:** with the eraser in hand and the highlighter last used, the shelf's chip is an empty ring.
- **Later:** controls the mockups show that do not exist today (highlighter tip shape in the tray,
  multi-select eraser filter) are not added.

## 12. Trays (UI-D2b): Shapes, Text, Insert, More tools

Design: `Trays.dc.html` and `Insert.dc.html` in `docs/images/desk-mockups/`. Code: `shell/DeskTraysAdd.kt`.
Same chrome, anchoring and Esc behaviour as section 11. They set the same tool state and saved settings as
existing tool settings.

- **Best apps:** Goodnotes, Notability and Freenotes show shapes, text styles and stickers as visual grids in
  one panel, with fine settings folded away. We do the same, in our own layout.
- **Shapes:** 11 shapes (Line to Star), 8 line colours, line width (typed value, slider), Solid / Dashed /
  Dotted, Fill (No fill, 8 colours, Light / Soft / Strong / Solid; hidden for a picked line), More options
  (unfolds: angle, object and grid snapping, equal sides). A change also restyles picked shapes, as one
  undo step each.
- **Text:** 10 to 32 pt, 8 colours, Bold / Italic / Underline, Left / Centre / Right, lists (No list, bullet,
  dash, numbered), Sans / Serif / Mono / Hand, More options (unfolds: line spacing, background).
- **Insert:** Picture, Recall tape, Flashcard; sticker colour (6) and 12 stickers; Add page (Ctrl+Enter).
  Tape and Card options rows appear while those tools are in hand. Choosing anything closes the tray. Adding
  a page is undoable.
- **More tools:** Fill, Laser pointer, Cover and retype (PDF notebooks); with Fill in hand, fill colour,
  strength (Solid / Strong / Soft / Light), gap closing (Off / Small / Medium / Large) and More options
  (closed shapes, loops of ink, page edge). The Study rows moved to the More menu in UI-D3a (section 13).
  "Hidden area" is not a tool of its own today (it is a mode of Recall tape), so it has no row.
- **Explanations:** one line at the foot of Shapes, Text, Insert and the Fill settings.

### Trays: still shallow (after UI-D2b)

- On short windows the taller trays (Pen, Shapes, Text, More tools) scroll; the fade says so, there is no
  scroll bar.
- Shapes "More options" has no corner radius or arrowhead settings, and Text has no box border: the app has
  none of them.
- The highlighter has five colours (the mockup shows eight) and no tip choice in the tray; it keeps the
  quick opacity stops.
- The eraser removes All, Pen only or Highlighter only; the mockup's multi-select filter does not exist.
- "All pens" (stars, editing) is still the old sheet, opened from "Star and edit pens" in the type grid.
- Select text (PDF) keeps the plain popover.
- On the tablet only the Text and Insert trays were opened (Top and Bottom, both orientations). Shapes, More
  tools and the compact Pen tray were not checked there, nor Left and Right.

## 13. Everyday sheets and menus (UI-D3a)

Design: `More`, `Arrange`, `Pages`, `Find`, `Share` and `Palette` `.dc.html` in `docs/images/desk-mockups/`.
Code: `shell/DeskSheets.kt`, `ShellSelection.kt`, `ShellPages.kt`, `PagesPanel.kt`, `ShellMenus.kt`.
No new features or saved settings, and undo and redo are as before.

- **Best apps:** Goodnotes, Notability and Freenotes keep one grouped page menu, a short bar over a selection,
  a thumbnail drawer and a small export card. We do the same, in our own layout.
- **More menu:** Search actions (Ctrl+K) on top; Page (Add page, Go to page, Page setup, Bookmark this page,
  Bookmarks), Study (Flashcards, Recall, Study timer), View (Focus mode, Tool shelf position), App (History,
  Settings). Two columns from 640 dp wide, else one; it scrolls when the window is short.
- **Selection bar:** Beautify (ink only), Copy, Recolour, Delete, Transform, More. Below 480 dp the pills are
  icons. Every icon has a label. Transform: Flip, Turn, Move to page. More keeps the rest (Duplicate, Cut,
  Copy to page, shape, fill and text settings).
- **Pages:** a drawer across the foot: thumbnails in one row with a ribbon on bookmarked pages, the current
  page marked, Add page at the end. Chips: Select, Reorder, Insert page, Paper, Size, Bookmarks, Insert from.
  Select mode deletes; Reorder is select mode with To start and To end only. Drag still moves a page.
- **Find:** replaces the title row: Close, field with the match count, Previous, Next; Match case, Whole words
  and Contents on the same row from 900 dp, else on a second row.
- **Share:** a centred card with PDF (preselected), PNG and .anote, the handwriting toggle, and one Export
  button.
- **Action search:** a 580 dp card with the shortcut column and a line of key help where shortcuts are shown.
- **Keys:** Ctrl+K, Ctrl+F, Enter, Up, Down and Esc work as before.

Differences from the mockups:

- The accent is the Desk blue, not the mockups' teal; no display font.
- More: Tool shelf position is added under View; the last group is labelled App; Search actions is a field on
  top.
- Selection bar: today's action names ("Turn left", not "Rotate left 90°"); no "1 line selected" label.
- Pages: no separate Page setup chip (Paper and Size are the page setup); Select, Insert page, Size and Insert
  from are added; the drawer is taller.
- Find: no Notebook / Page switch and no strip of pages with matches (neither exists); three option chips added.
- Share: no page range, no "Typed text" format (it is the handwriting toggle), no paper toggle, no system
  share or "Back up all notebooks".
- Palette: today's groups and names; matched letters are not bold.

### Sheets and menus: still shallow (after UI-D3a)

- PNG and .anote exports now take two clicks in Desk (pick, then Export).
- In a short window the Transform popover scrolls when the selection leaves little room.
- On a narrow tablet column the fourth shelf position ("Right") wraps to a second line in the More menu.
- Inside the Pages drawer, the Paper, Size and Insert page sections and the Bookmarks sheet have the Desk
  colours only, not a new layout.
- The selection bar stays up while the Pages drawer is open.
- Find, Share and the action search were not checked on the tablet; Left and Right shelves were not captured.


## 14. Library, Settings, Study, Beautify (UI-D3b)

Spec written before the code. Design: `Library`, `Settings`, `Study` and `Beautify` `.dc.html` in
`docs/images/desk-mockups/`. Desk only. No new features and no new saved settings; undo and redo are as before (library and settings changes
are not notebook edits).

**Decisions (owner, UI-D3b):**
- Share keeps the Export button. Reorder in the Pages drawer stays as it is.
- The Desk accent is teal. The Fraunces title font comes later.
- Mockup-only controls (Find's Notebook/Page switch, Share's page range and "Back up all notebooks") go to the
  feature backlog in `docs/feature-audit.md`, not this phase.

**Best apps:** Goodnotes and Notability show notebooks as covers on shelves with search and create on top, and
group settings in a list with a search field. We do the same, in our own layout and drawing.

### 14.1 Fixes from D3a
- **Accent:** teal in the shared Desk tokens (light, night and shelf); every text pair still passes WCAG AA.
- **Transform popover:** placed where it fits whole (above or below the bar, else beside the selection, else over
  it); it scrolls only when the page area itself is shorter than the popover.
- **Selection bar:** hidden while the Pages drawer is open; the selection is kept.
- **More menu:** the four shelf positions are one segmented row, so "Right" no longer wraps.
- **Pages drawer:** one help line.

### 14.2 Library
- Warm desk. Title "Your notebooks"; then Focus timer, **Import PDF**, **New notebook** and **Settings**; in a
  narrow window the buttons wrap under the title.
- Search titles (a pill, with Clear and the result count), as today.
- Filter chips as today: All, Recent, Favourites, No folder, tags. The folder row (path, subfolders,
  + Folder) and its rename, move and delete stay.
- Each notebook is a book standing on a shelf: a cloth cover in one of six colours (picked from its id, so it
  never changes), a spine, the first page as its label, the favourite star. Title, pages, date, folder and tags
  under the shelf; the More menu is unchanged (rename, move, favourite, tags, export, delete).
- The **Focus timer** button opens the Study timer (the Study sheet's Timer tab) in a card, with its countdown
  on the button while it runs. It replaces the old dialog and its Quiet screen switch: Focus mode is started
  from the writing screen (More > Focus mode, or the sheet's Timer tab).

### 14.3 Settings
- Back and "Settings", a search field, then the groups: Pen and input, Layout, Handwriting, New notebooks,
  Pages and zoom, Undo and redo, Library and backup, Appearance, Developer, About.
- From 720 dp wide: the group list on the left and the chosen group on the right, using the full window width.
  Narrower: one list of all groups.
- **Advanced** (folded, in Pen and input) holds the pen and input options: pressure curve and strength, the
  pressure test, brush quality, live drawing, the frame-time switches and the pen test. On Windows the input
  settings block (pen input and pressure) is shown as it is.
- Search shows every setting whose name or keywords hold all typed words, across groups, Advanced ones too.
- Only today's settings; a group with nothing on this device (Handwriting without a recognizer, Library and
  backup without backup actions) is not listed.

### 14.4 Study sheet
- Recall, Cards and Timer in desk cards; same controls. In a short window the sheet takes more of the height
  (up to 80 %) and fades at the foot while there is more below, so the Tape / Hide area row and everything
  under it are reachable by scrolling.

### 14.5 Beautify sheet
- Desk cards for the preview of the typed result, the words (read text, Keep ink, other guesses) and Lettering
  (font, Straighten). Cancel and Apply as today. Retype ("Edit text") in the same style.

### 14.6 Keys
Unchanged: Ctrl+K, Esc (closes one layer: the timer card, a dialog, a sheet), and the shortcuts of the writing
screen.

### 14.7 Differences from the mockups, and still shallow (after UI-D3b)

Differences:
- **Library:** no "Continue where you left off" or "Ready to review" panels, no Sort control, no "New" book at
  the end of the shelf, and no Folders / Tags tabs (the app has none of these as such; folders and tags are
  chips). Search finds titles, not handwriting. The covers show the first page, not a written name label.
- **Settings:** today's groups and controls. No Study group (the timer's lengths are in the Study sheet), no
  Palm rejection, Stylus button or Smoothing rows (no such settings); New notebooks, Pages and zoom, Undo and
  redo and Developer are added.
- **Study:** still a sheet with three tabs. The mockup's study screen (bottom bar with Hide all, Reveal all,
  Review and the timer; the flashcard on the page) does not exist.
- **Beautify:** the preview shows the typed result only, not the handwriting beside it; no Replace / Keep both /
  Copy text, no language or spelling chips in the sheet; Cancel and Apply as before.

Still shallow:
- The library's dialogs (New notebook, Rename, Move, Tags, Delete, folder actions, Export) and the card menu have
  the Desk colours only. The New notebook button sits in the header at every size.
- Settings rows keep their old Material controls (chips, sliders, switches) in Desk colours. On Windows the
  pen input block, pressure curve included, is not folded under Advanced. The chosen group and the search words
  are not kept after leaving Settings. Esc does not clear the search field.
- A very wide window leaves the right part of the shelf empty, and a shelf board ends at its last book.
- The selection bar stays up behind the Beautify sheet in a narrow window.
- On the tablet, with the system in dark mode and the app set to Light, the status bar icons are white on the
  light desk.
- Not checked on a device: the Beautify sheet, the library's timer card, Settings' Advanced and search, a phone
  window.

## 15. Tips, Focus and Laser, Windows extras (UI-D4)

Spec written before the code. Design: `FirstRun`, `Present`, `Windows` and `Palette` `.dc.html` in
`docs/images/desk-mockups/`. Desk only; Focus mode and the laser work as before,
and pen and canvas input are not touched.

**Best apps:** Goodnotes and Notability point out a few gestures once, on the real controls, with a way past.
Presentation modes keep one way out and a short note on screen. Desktop note apps name shortcuts on hover, give
the page a right-click menu and can keep pages or an outline open beside the page. We do the same, in our own
layout and drawing.

### 15.1 First-run tips
- The first time a notebook opens in the Desk on this device, the screen dims and three notes point at the real
  controls: the pen ("Tap the pen in your hand to open its options; tap it again to close them"), Undo ("Hold
  Undo for History") and More ("Pages, study, history and settings are in More"). A "Quick tour, 3 tips" pill has
  **Skip**.
- The notes are placed from where those controls really are, on all four shelf edges and when Undo is in the top
  bar; they stay in the window and never overlap each other.
- Skip, a tap on the dim screen or Esc closes it. Nothing under it can be touched or drawn on while it shows.
- Saved per device (`hints.desk`), once closed. **More > Help > Quick tour** (also in the action search) shows it
  again. Not a notebook edit, so not in undo history.
- **Hold Undo** opens History in the shelf as well as in the top bar (the shelf's button did not do it before).

### 15.2 Focus mode and Laser pointer
- Focus: the only control is a round dark **Exit focus mode** button at the foot (end side; start side when
  left-handed), with the study timer beside it while it runs. Esc and F11 work as before.
- Laser in hand: a small dark pill at the foot of the page, "Laser pointer: the trail fades when you lift" (for
  Dot only: "the dot goes when you lift"). It takes no input, so the laser passes under it.

### 15.3 Windows only
- **Tooltips:** shelf tools and buttons, top-bar buttons and the ink, page and zoom chips show their name, and
  their shortcut when they have one, on hover.
- **Right-click on the page:** Paste, Insert picture, Add page, Page setup, Select all, as a Desk card with icons
  and shortcuts. Same actions and disabled reasons as before.
- **Side panel:** from 1100 dp of window width, a docked panel with tabs **Pages**, **Contents** (Bookmarks without
  a PDF outline) and **History**, showing what today's sheets show. Toggled by a top-bar button, **More > View >
  Side panel**, the action search, or **F9**. It stands beside the page area, never over it, on the side away from
  the shelf. While it is open, Ctrl+H, Ctrl+Shift+G and Ctrl+Shift+M change its tab instead of opening a second
  copy. Another sheet (Study, Beautify, pen settings) takes its place until closed. It steps aside in Focus mode
  and in a narrower window, and comes back. Esc closes only what is open inside it (select mode, Insert page);
  the panel is a view setting. Open state and tab are saved (`ui.sidePanel`, `ui.sidePanelTab`).
- No menu bar.

### 15.4 The default checklist (updated after UI-Default)

Desk opens for everyone (section 16).
- **Upgrades:** Desk opens for everyone. The app removes the old layout preferences when it loads settings.
- **Back in text fields, Focus exit in dark, ink chip on a short side shelf:** fixed (16.2, 16.3).
- **Checked on the tablet in UI-Default:** fresh start in portrait (library, notebook, tips), Back in the new
  notebook title, pen width and Beautify word fields, Focus exit in dark, a Left shelf in landscape at font 1.3,
  the Beautify sheet.
- **Checked on Windows in UI-Default:** fresh start, the side shelf, Focus exit in dark, the Shapes tray at 480x800.

Remaining:
1. **Check on devices:** phone-sized windows, gesture navigation and predictive Back (the tablet is Android 11),
   the Right shelf on the tablet, the Shapes, More tools and compact Pen trays, Find, Share, action search,
   Settings' Advanced and search, Back in the on-page text box.
2. **Fix or rule out** the old report of a tray opening far from a side shelf after switching Left to Right.
3. **Measure pen latency** with the desk painting.
4. **Finish the skin-only parts:** library dialogs and card menu, Settings' Material controls, the Paper / Size /
   Insert page sections and Bookmarks sheet, the Select text popover.
5. **Dark paper:** black ink is hard to see on it (a setting, off by default).
7. **Owner decisions still open:** the Fraunces title font; a stylus button action and pen-halo radial (pen input).

### 15.5 Differences from the mockups, and still shallow (after UI-D4)

Differences:
- **Tips:** the "Quick tour" pill is in the middle of the screen (at the top it would sit on a top shelf); notes
  point with a line and dot, not a tail; the three controls stay undimmed; the pen note says "the pen in your
  hand" because a tap on another tool only picks it.
- **Laser:** "Laser pointer", not "Laser pen".
- **Side panel:** the same content as today's sheets (chips and a thumbnail grid, not rows captioned Bookmarked /
  Current page). No menu bar (File, Edit, View, Tools), as asked.
- **Right-click menu:** no extra rows or separators beyond the five actions.
- **Tooltips:** the app's existing bubble and position (above the control, over its neighbour in a side shelf).

Still shallow:
- The side panel has one width and cannot be dragged wider. The Outline / Bookmarks choice inside it is not saved.
- Insert, More tools, Back and More have no shortcut, so their tooltips show the name only. The corner marks on the
  shelf tools and the notebook title have no tooltip of their own.
- The laser hint stays while the laser is in hand and covers a short strip at the foot of the page area.
- The tips say "tap" and "hold" with a mouse too.
- In a short window with a right-hand shelf, the More note lies over part of the shelf while the tips show.
- Laser, the tooltips, the page menu and the side panel were checked on Windows only; on the tablet the tips
  (Top and Bottom, both orientations) and Focus mode were checked.

## 16. Desk is the only layout

Spec written before the code. No new features, settings or controls; pen and canvas input are not touched.

### 16.1 Upgrading to Desk

The app opens Desk for fresh installs and existing profiles. On settings load, it removes
`ui.newLayout` and `ui.shellStyle`. An explicitly selected Classic frame-time setting becomes
the Desk diagnostics setting. The migration retains the other preferences and the first-run
tour flag.

### 16.2 Back and text fields (Android)
Every text field in the Desk behaves the same: **the first Back closes the keyboard and leaves the field; the
next Back closes the sheet, dialog or screen.** So the app drops the field's focus when the on-screen keyboard
goes away (however it was closed), and a Back that reaches a focused field with no keyboard up leaves the field
and carries on to close what it is in.

### 16.3 Other fixes
- **Focus exit button, dark mode:** a lighter surface and a visible edge. Light mode is unchanged.
- **Side shelf, short window (landscape, large font):** the ink chip is pinned at the foot of the shelf and
  always whole; the tools above it scroll, with a fade while there is more.
- **Shapes tray at 480x800 (Windows):** it scrolls, with the same foot fade as the other trays. Checked, with a
  test.

### 16.4 Still shallow
- In a dialog, the first Back closes the keyboard but the field can still look focused; the next Back closes the
  dialog.
