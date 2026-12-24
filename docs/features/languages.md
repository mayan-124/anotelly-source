# Languages

Written 23 December 2026, before the code.

## What we build
The app's own words in Hindi, Spanish, French and German besides English, chosen in Settings or taken from the device. Dates follow the language.
A word without a translation shows in English, never a code. What the user wrote is never translated.

## How
English stays the source in the code. The app's text component looks the sentence up in a table for the language, also for sentences with numbers and names in them.
A test lists the coverage of each table and checks that every number and name placed in a sentence is still there.

## Left for later
A review by native speakers (these were written by an AI), right-to-left languages, names spoken by screen readers.

## What is still shallow

Written after building, 23 December 2026. Nothing below has been tried by hand on a tablet or in the running Windows app; it was checked by automated tests and pictures of the screens.

- About 2,035 sentences are translated, which is every sentence a user normally meets (24 December 2026). Font names, log lines, developer texts and one long help text about shapes stay English. All translations were written by an AI; no native speaker has checked them.
- Written by an AI. Native speakers should read all four before launch.
- Exported files, the sample notebook and the history of older steps stay English. The Windows file dialogs follow Windows.
