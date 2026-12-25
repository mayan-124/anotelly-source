# Settings

One screen on Android and Windows (`core-ui` `DeskSettings.kt`, `SettingsSearch.kt`).

## What the best apps do
Goodnotes, Notability and OneNote show a short list of sections, keep rarely used choices one level down, and search
settings by name.

## What we build
- Five groups: Pen and writing, Paper and pages, Appearance, Backup and sync, About. Each says what is in it.
- No setting is removed. Everyday switches are in plain view; large blocks wait under named headings, closed, each with
  one line on what is there. Longer explanations are behind an i mark.
- Wide window: groups beside the chosen one. Phone: a list of groups. Back returns to the list.
- "Are my notes safe?" shows the answer and every check.
- Explanations are one short line in simple words.
- Search: skips small words ("how to turn on"), looks at names, other words for them ("bin", "password", "night") and
  the names in the app's language, forgives a slip when nothing matches as typed, puts the best first, and says where
  each result lives; its heading goes there. With nothing found it offers words to try.
- Windows: typing on arriving searches, Enter opens the first result, Escape clears.

## Left for later
- Highlighting the one row that matched inside a block.
- Recent searches.

## What is still shallow
- A search result shows a whole block (all of Handwriting, say), not only the matching row.
- The other words search knows are English; in other languages only the shown names match.
- Blocks under the headings keep their earlier controls and explanations; only Backup, Trash and Undo were tidied.
- Not yet checked on the tablet.
