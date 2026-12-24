# Handwriting to text, with review

Spec written before the code. Research: [recognition-spike.md](../recognition-spike.md).

## What the best apps offer

- Goodnotes, Notability, Freenotes: lasso handwriting, convert to typed text, in many languages;
  downloaded language packs; search in handwriting.
- OneNote: Ink to Text on a selection; "Ink Replay" and undo bring the ink back.
- Notability and Goodnotes also offer a handwriting-like or "tidy my writing" result.
- Common weakness: the text replaces the ink with no chance to check it first.

## What we build

**The command is "Beautify"**: the result is typeset in a handwriting font (Kalam), in place.

1. Select writing with the lasso, tap **Beautify** (Windows: `Ctrl+Shift+B`).
2. A **review sheet** lists each recognised word: editable text, the engine's other guesses as
   chips, "keep as ink" per word, and a preview of the page area as it will look.
3. Nothing changes until **Apply**. Apply is one undo step; **Undo brings the ink back**.
4. Later, lasso a converted word: **Show original ink** removes the text and shows your strokes;
   **Edit text** reopens the review sheet for it.

### Recognition

- One interface (`core-ink`, `recognition`), two engines: ML Kit Digital Ink (Android), the
  built-in Windows recogniser through the flat API and JNA (Windows; DLL path and CLSID from
  `HKLM\SOFTWARE\Microsoft\TPG\System Recognizers`).
- Strokes are split into lines, then words, from geometry (horizontal gap) combined with the
  pause between strokes. A late dot or crossbar joins the word it sits over.
- Each word is recognised with the text before it on the line as context and the line's size as
  the writing area; the whole line is also recognised, and its reading is preferred when its word
  count matches ours.
- Highlighter strokes and tape are never recognised or hidden.

### Stored data

- Stroke start time (epoch ms): stroke extension 4. Additive, **no format version change**: old
  readers skip it (and drop it if they re-save the stroke).
- `inktext` page element: `strokeIds`, `outlineAsset`, `font`, `layout`, `lang`, `alternates`,
  `textVersion`. The original strokes stay on the page, hidden while the element is there.
- Glyph outlines are built once, stored as a notebook asset and drawn from that on both
  platforms and in exports, so the look never depends on the device's fonts.
- **Format version 4, only for notebooks that contain an inktext element.** Apps that read up to
  version 3 refuse them rather than dropping the data.

### Pair behaviour

Eraser (either mode) touching a converted word removes the text and its ink in one step. Lasso
move, scale, rotate, recolour, copy, cut, paste, duplicate and page duplication act on both.
Hidden strokes cannot be erased or lassoed on their own. If the outline asset is missing, or
none of the strokes exist any more, the element is not drawn and any ink shows.

### Settings

| Basic | Default |
| --- | --- |
| Language | Device language if supported, else English (US) |
| Font | Kalam Regular (also Light, Bold) |
| Unify size per line | On |
| Snapping intensity (0 = where and as wide as written, 100 = straight and even) | 50% |
| Keep numbers and symbols as ink | On |
| My words (user dictionary) | Empty |

| Advanced | Range | Default |
| --- | --- | --- |
| Word gap (share of letter height) | 0.2 to 1.2 | 0.9 |
| Pause that suggests a new word | 150 to 1000 ms | 400 ms |

Android: language model download (about 25 MB) with progress, delete, offline and missing-model
states, and a notice about ML Kit's usage metrics. ML Kit is started only when first needed.

## Left for later

| Item | Why |
| --- | --- |
| A pen-button action for Beautify | Pen buttons switch tools; they have no action on a selection yet. |
| Beautify while writing | Excluded from this batch: no engine is accurate enough to replace ink unasked. |
| Search in handwriting | Excluded from this batch. |
| Importing fonts, other bundled fonts | Needs its own import and licence checks. |
| Right-to-left scripts and scripts Kalam lacks (Bengali, Tamil…) | No glyphs; would need more fonts. |
| WinRT `InkAnalyzer` | Not proven from the JVM; our own grouping is used. |
| Dynamic bold, snapping to ruled lines | Separate layout work. |
| Telling drawings and maths from writing | No reliable signal; the review sheet is the safeguard. |

## Still shallow

Filled in after building: see [progress-handwriting.md](../progress-handwriting.md).
