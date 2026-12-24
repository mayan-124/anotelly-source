# Android: a clean screen

Asked for on 25 December 2026: the Android app feels bloated; make it clean, accessible and easy, and leave Windows as it is.

## What others do
- **Android guidance (Material 3):** one app bar, actions that do not fit under a ⋮ menu, controls at least 48 dp, layouts by window width (under 600 dp a phone), one main button to make something new.
- **Note apps:** one slim bar of tools; rarer things one tap away. Users complain when a floating bar lies over the top of the page and when a toolbar redesign adds clutter.

## What was wrong (seen in pictures of the current screens)
- Phone, writing: two floating bars, the highlighter cut off and the eraser out of sight, 7 + 8 controls.
- Phone, library: the first notebook began two thirds down, under a tall header, three cards, three rows of chips and a row of buttons.
- Settings: every group open in one very long page.

## What we build
**Android only.** `LocalAndroidUi` is set by `app-android` alone; Windows never sets it.

- **Writing, phone upright:** a top bar (Back, title and page, Undo, Redo, the finger switch, Add page where it fits,
  Pages, More) and a tool bar at the foot (the tools that fit, Beautify, ink colour, Add). The page stands between them.
- **Writing, tablet:** one bar at the top (Back, title, tools, Beautify, colours, Add, More; the tools take a second row
  in a narrow window) and a second bar down the right side, on the left for a left-handed writer: Undo, Redo, the finger
  switch, Add page, Pages, Share. A phone on its side has the same, without Share.
- **Only what is used most is outside:** pen, highlighter, eraser, select, shapes, text, picture, Beautify, colour and Add.
  Everything else is under **Add** or **More**. The tool in hand is always in the bar.
- **A finger writes** as soon as a notebook opens; two fingers move the page. The finger switch turns it to scrolling.
- **Every picture has its name under it** (asked for after trying the first version): the bars, the menus and the
  library's places and buttons. Folders, tags, titles, warnings, settings and sort choices are words as before.
- **Icons:** Google's Material Symbols Rounded (Apache 2.0, chosen 25 December 2026), filled when chosen.
- **Everyday words** where a name is still shown or spoken (English only): for example "Select" for Lasso, "Study cards"
  for Flashcards, "Paper" for Page setup, "Full screen" for Focus mode. The list is `PlainWords.kt`; the tool search
  finds both.
- **More:** a few named pictures; All tools unfolds every action.
- **Add:** what can be put on the page; stickers unfold from their own picture.
- **Library:** search with a More menu, one row of places, the books, and buttons for PDF, Quick note and New.
  Sort, view, select, week, study plan, timer, Trash and Settings are in More.
- **Settings on a phone:** a list of groups; a tap opens one. Back returns to the list.
- **Choice:** Settings, Layout: Simple (default), Floating, Shelf.

## Left for later
- A bar that hides while the pen is down.
- A switch to hide the names, for those who know the pictures.
- Material You (the system's colours).

## What is still shallow
- Not tried on a phone or with TalkBack. On the tablet only the first version's screens were tried.
- With fingers writing, a palm that rests before the pen comes near can leave a mark; the finger switch stops it.
- The pen, shape and study sheets, and Settings' pages, are as before.
- "Beautify" keeps its name: it is the app's main feature.
- The dashboard cards (Continue, Your week) are gone on Android; the week and review are in the menu.
- Dark mode and the largest text size were not looked at for the new bars.
