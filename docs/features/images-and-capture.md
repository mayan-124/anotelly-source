# Images and capture

Batch 1 of `docs/gap-audit.md`: get things into a notebook. Paste, drag and drop, share and "open
with", add a PDF to an existing notebook, camera, document scan, crop and picture editing.

Status **implemented on features-batch with exceptions recorded below**. The approved design
and original baseline below date from 14 December 2026 at commit `04f2dcc`. See the
[tablet checklist](#tablet-checklist) and [remaining gaps](#what-is-still-shallow).

## What the best apps offer

From general knowledge of these apps, not checked in them for this spec.

- **GoodNotes, Notability:** paste and drag in pictures and files, share into the app from any other
  app, import a PDF into an existing notebook at a chosen place, camera and document scan, rectangle
  and freehand crop, lock.
- **Samsung Notes, OneNote:** camera and gallery insert, scan with edge detection and straightening,
  picture filters, paste from the clipboard, alternative text (OneNote).
- **Freenotes, Xodo:** import pictures and PDFs from other apps, insert and merge PDF pages.

## What exists today

- Insert one PNG, JPEG or PDF first page from a file picker, scaled to at most 2400 px.
- Tap or drag a box to place it. The lasso moves, scales, rotates and flips it.
- A picture or PDF page can be a page's custom paper (stretched to the page).
- A PDF becomes a new notebook. It cannot be added to an existing one, and pages copied from a PDF
  notebook arrive blank.
- Copy and paste work inside the app only.
- Android accepts nothing from other apps. Windows takes only a `.anote` file argument.
- **Photo orientation is not read** (no EXIF handling in either importer), so a phone photo can
  arrive sideways.
- On Android, if the app is restarted while the picker is open, the picture is dropped with a message.

## What we build

The tablet is the main device and is designed for first; Windows is second and gets the same
features.

### 1. One import path

Every source below hands its data to one shared importer, so they all behave the same.

- Accepts PNG, JPEG, WebP, GIF (first frame) and BMP; HEIC and HEIF on Android; PDF.
- Turns photos upright from their orientation tag, then drops all photo metadata, including location.
- Stores PNG or JPEG only, so every notebook opens on both platforms.
- Default limit 2400 px on the long side. Advanced: 2400 or 4096, and JPEG quality.
- Several files at once: each picture is placed with a small offset and all are selected. The whole
  drop, paste or share is **one undo step**.
- Placement: the drop point, or the middle of the visible part of the page, at most 60 % of the page
  width, always inside the page.
- A file that cannot be read says which file and why. The others still arrive.
- Very large files are decoded at reduced size so the app does not run out of memory. Work runs off
  the screen thread, with a progress line and Cancel after one second.

### 2. Paste

- Android: a **Paste** item in Insert, and long-press on an empty part of the page with a finger.
- Windows: `Ctrl+V` at the pointer, and right-click on the page.
- Takes pictures, files (pictures and PDFs) and plain text. Text becomes a text box.
- **Which clipboard wins:** copying ink or elements in Anotelly also leaves a marker on the system
  clipboard. If the marker is still there, paste gives the ink; if something was copied elsewhere
  since, paste gives that.
- **Copy image** on a selected picture puts it on the system clipboard. Copying a selection of ink as
  an image belongs to batch 3.

### 3. Drag and drop

- Pictures and PDFs from another app: Android split screen, Windows Explorer and browsers.
- The page under the pointer is outlined while dragging. Dropping outside a page uses the nearest
  visible page. Dropping on the library makes a new notebook.

### 4. Share into the app, and "open with"

- Android: Anotelly appears in the share sheet and "open with" list for pictures, PDF and `.anote`
  files, one or many.
- A sheet asks where they go: **this page**, **new pages** after the current one, **another
  notebook**, or a **new notebook**. The last choice is remembered. A lone PDF defaults to a new
  notebook.
- Content shared while the app is starting, or while a dialog is open, waits and is not lost.
- Windows: the app accepts picture and PDF paths as arguments and hands them to the running copy, so
  "Open with" and dragging onto the shortcut work. We do **not** register as a default for `.pdf` or
  picture types.

### 5. Add a PDF to an existing notebook

- From Insert, the Pages panel, a drop or a share: choose the file, **which pages** (all or ranges),
  and **where** (after this page, start, end). Default: all, after this page.
- The chosen pages are appended to the notebook's one background PDF, and notebook pages point at
  them. Existing page numbers in that file never change, so existing ink stays on its page.
- Text stays selectable and searchable.
- "Insert from…" carries PDF backgrounds across with the same mechanism, which fixes the blank pages.
- The new PDF is written to a temporary file and swapped in only when complete. Undo removes the
  pages; the appended PDF data stays unused in the file.
- Password-protected and damaged files are refused with a message (passwords are batch 8).

### 6. Camera

- Android: **Take photo** in Insert opens the system camera. No camera permission and no new library.
- The photo goes onto the page, or to a new page. The pending request is saved, so a photo survives
  Android restarting the app.
- Windows: no camera capture; the menu item is not shown. Importing and straightening a photo works.

### 7. Document scan

- Android: **Scan document** opens Google's ML Kit document scanner: edge detection, straightening,
  several pages, filters, import from the gallery.
- Each scanned page becomes a new notebook page of the same shape with the scan as its paper
  (default), or a picture on the current page. All pages from one scan are one undo step.
- If the scanner is unavailable (no Google Play services, under 1.7 GB of memory, download failed),
  the app says why and offers Take photo with **Straighten** (below).

| Dependency fact | Value |
|---|---|
| Artifact | `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0` |
| Added to app download | about 300 KB (Google's figure; the debug APK is 65.4 MB today). To be measured |
| Camera permission | none |
| Requirements | Android API 21+, 1.7 GB RAM, Google Play services |
| Offline | Scanning runs on the device. **Google Play services must download the scanner before first use**, so the first scan needs a connection |
| Price | not stated on the pages read; to be confirmed against the terms before adding |
| Data | ML Kit reports device, app and performance diagnostics to Google; its disclosure page does not list the document scanner separately |

Sources: [overview](https://developers.google.com/ml-kit/vision/doc-scanner),
[Android guide](https://developers.google.com/ml-kit/vision/doc-scanner/android),
[data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).

**Gate before it is added:** on the tablet, after the first download, a scan must work in airplane
mode, and the terms must show it is free. Google's pages do not promise the first. If either fails,
the scanner is left out and you are told; Take photo and Straighten still ship.

### 8. Editing a picture

Select a picture (tap it with the Insert picture tool, long-press it with a finger, or use the lasso)
to get its bar: **Crop, Adjust, Replace, Copy image, Lock, Set as paper, Delete**.

**Crop** (full screen, with Cancel, Reset and Done):

- Rectangle with corner and edge handles. Ratios: free, original, 1:1, 4:3, 16:9.
- Freeform: draw the outline to keep; the rest becomes transparent.
- Turn 90°, and straighten by up to ±15°.
- **Straighten (corners):** drag four corners onto the edges of a photographed page to remove the
  perspective. Our own code, shared by both platforms; no edge detection.

**Adjust:** brightness, contrast, opacity, grayscale, and a "Document" preset (white background,
darker writing). Live preview.

**Lock:** a locked picture is ignored by the lasso, drag and delete keys, so you can write over it
without moving it. Tap it with the Insert picture tool to unlock.

**Set as paper:** make it this page's background, **Fit** (default) or **Fill**.

**Description:** optional alternative text, read by screen readers for this picture.

All editing is **non-destructive**: the original stays, Reset returns to it, and each Done is one
undo step. Pictures stay under the ink, as today.

### Settings, shortcuts, help

Advanced (Settings, "Pictures and imports"): stored size and JPEG quality, default place for shared
files, default scan result (new pages or picture), long-press to paste on or off. All saved.

| Windows | Action |
|---|---|
| `Ctrl+V` | Paste at the pointer |
| `Ctrl+I` | Insert picture |
| `Ctrl+Shift+I` | Add PDF pages |
| `Ctrl+Shift+J` | Crop the selected picture |
| `Enter`, `Esc` | Apply or cancel crop |
| Arrows, `Shift`+arrows | Nudge the selected crop handle |

No new pen-button actions (button mapping is batch 6).

A short explanation sits in the Insert menu, the share sheet, the crop screen and the scan result
choice.

## File format and compatibility

Your rule: old apps must open new notebooks without losing ink, and the new app must open old
notebooks perfectly.

**No `formatVersion` bump.** A higher number makes an older app refuse the notebook. Instead:

- A **version marker**, `"minorVersion": 1`, is added to the manifest, written only when a notebook
  uses something below. Older apps ignore unknown fields.
- New optional element fields only: `sourceAssetId` (the original picture), `edit` (crop, corners,
  turn, adjustments), `locked`, `alt`. No new stroke data, operation types or element kinds.
- **Edited pictures are saved already rendered.** `assetId` points at the finished picture, so an
  older app shows the same crop and adjustments, and no renderer or exporter has to apply them.
- Added PDF pages use the existing `pdf` record and page fields.

What an older app loses if it **saves** such a notebook: the marker and the new fields. The picture
keeps its cropped look but can no longer be reset to the original from the manifest, and it is no
longer locked. Ink is not affected.

"Old app" means the build at `39c9d3c`. Older builds that already refuse a version 3 or 4 notebook
keep doing so; this batch does not change that.

Tests, both directions:

- **Old to new:** notebooks written by the current build (versions 2, 3 and 4, with ink, pictures and
  a PDF) are checked in as fixtures. The new code opens them with every stroke and element equal.
- **New to old:** a frozen copy of the current manifest and element readers in the tests opens a new
  notebook and finds every stroke. At the end of the phase the real old build is also run once on the
  same file.

## Edge cases to cover

- Empty, unsupported, truncated or huge files; a picture over 100 megapixels; a PDF with hundreds of
  pages; mixed sizes and rotated PDF pages.
- Transparent pictures, on dark paper and in PDF and PNG export.
- Permission to read a shared or dropped file ending early (copy it first).
- Undo and redo of crop, lock, paper, multi-file import and added PDF pages; reopening the notebook.
- Backup, restore and `.anote` round trips after pages are added to the PDF (restore compares PDF
  identity, so this needs its own test).
- Low storage: nothing half-written, and the existing PDF is never damaged.
- Page covers, thumbnails, search index and PDF cache refresh after pages are added.
- Crop handles usable by finger and stylus at every zoom; the pen never writes while crop is open.

## Protected code

This batch needs none: paste, drop and crop work in shared screens and platform entry points.
Long-press is planned in the shared touch observer. If it turns out the protected router has to
change, long-press is dropped (Paste stays in Insert) and you are told; your approval covers batches
5 and 6 only.

## Build order

1. Importer, orientation fix, paste, drag and drop, compatibility fixtures.
2. Share and "open with", add PDF pages.
3. Crop, straighten, adjust, lock, set as paper.
4. Camera, then the scanner behind its gate.

At the end: the full test run once, and a tablet check of the changed screens with a real stylus.

## Left for later, and why

- **Automatic edge detection of our own**, and scanning on Windows: large, and the tablet has the
  scanner.
- **Layer order and grouping of pictures:** batch 3, with all other selections.
- **Selection as image, share selection:** batch 3.
- **Password-protected PDFs:** batch 8.
- **Text recognition in pictures and scans:** a new model, so a separate decision.
- **Removing unused pictures and PDF data from a notebook:** the edit history can still need them.
- **Web pictures dropped as links only:** would need network access; the app says to save the file.
- **Video, audio and other attachments:** outside this batch.

## Verification on 14 December 2026

The single full run passed 853 automated tests with zero skips and all three Windows
self-tests (Classic, Strip and Desk). Android lint reported 0 errors and 19 warnings.
The rebuilt debug APK is 65,559,846 bytes, up 135,438 from the previous local debug APK.
That delta covers the whole batch. No scanner library was included.

The pre-change build wrote v2, v3 and v4 fixtures with dummy ink, a picture and a PDF.
The current tests compare the loaded strokes and elements. A frozen reader checks the
rendered asset reference. The actual reader built from 39c9d3c also opened the new v4
archive and found one ink stroke, both elements, the asset and the PDF. Tests exercise
the clipboard marker, bad inputs, group undo, memory accounting, a large asset across
snapshot and history, PDF append and restore, projective sampling, masks, lock and reset.
The Windows runs are regression checks. They do not verify every new interaction.

## What is still shallow

The scanner is absent. Its two gates have not both been demonstrated. There is no scanner
dependency, camera permission, scan preference or working offline scan claim. The fallback is
Take photo, then Crop and Corners. The tablet checklist still needs a person with a stylus.

- A finger hold acts on release when fingers pan. With finger drawing enabled use Insert > Paste.
  Right-click pastes directly. The clipboard marker is plain text and can appear in other apps.
- The new share queue is in memory. It waits for startup and tracked editor dialogs. Process death
  during a share or picker, an untracked library dialog and native drag permission expiry still need
  device checks. The camera saves its target separately. A shared notebook opens as a notebook.
- Native providers and browser drops vary. Link-only drops cannot fetch a picture. Android HEIF
  support depends on the device decoder. The fallback decoder on Android 8 is more permissive
  about damaged data. File checks reduce risk but do not isolate the platform decoders.
- PDF insertion preserves page content and text, with no promise to merge document-level forms,
  outlines or links between documents. The PDF swap and the notebook operation log are separate
  writes. Interruption between them can leave unused PDF pages. Cancel cannot interrupt a native
  decoder or roll back an already finished file swap.
- The editor uses a separate preview for geometry. A freeform mask keeps the surrounding
  transparent canvas. Alternative text is exposed together on the current page, without separate
  accessibility focus targets for each picture. Replacing a picture starts a new original and Undo
  restores the old one. Set as paper flattens the result and Undo restores the element.
- The memory ceiling covers decoded pictures on a page. It cannot bound total process memory,
  all previously stored notebook assets, export buffers or the platform clipboard. No physical
  tablet memory profiling, low-storage fault injection or full UI exercise of every source yet.
- The old reader check uses the actual 39c9d3c reader on a new archive. It does not exercise
  the old app's interactive save UI. Opening and saving in the old app drops edit metadata.

## Storage and memory

The default is 2400 px and JPEG quality 90. Settings > Pictures and imports offers 4096 px and
quality 60–100. Dimensions retain the original aspect ratio. The selected picture bar reports the
encoded asset size, decoded size and total page memory in KiB. Scroll the bar to see the figures.
A unique picture costs width × height × 4 bytes when decoded in RGBA. A square at 2400 takes
21.97 MiB and at 4096 takes 64 MiB. A 4:3 photo at those limits takes 16.48 or 48 MiB.
The 64 MiB page allowance includes custom paper. A repeated asset on that page counts once.

| Path | Persistent cost per unique result | Memory while working |
|---|---|---|
| Picker, Gallery, Files, share, paste or drop as a file | One normalised JPEG for JPEG or opaque HEIF, otherwise PNG. Metadata removed. | Source staged on disk. Sampled decoder plus final bitmap and encoded bytes. |
| Camera | Same as photo import. Temporary camera JPEG removed after processing. | Camera app owns capture memory. Import uses the same decoder. |
| Windows clipboard bitmap | PNG, preserving transparency | System bitmap plus scaled RGBA and PNG bytes |
| Ink or element paste, duplicate, page copy | Zero new picture bytes for identical stored assets. Different notebooks each keep a copy. | Shared asset on page, separate caches possible across views |
| PDF as a picture or paper | First page rendered to PNG | One output bitmap plus renderer |
| PDF pages | PDF objects appended to the background file. No image asset. | PDF parser and page render cache, temporary replacement on disk |
| Crop, adjustments, straighten | Original retained plus one rendered PNG or opaque JPEG per distinct result | Source bitmap, pixel array, output array, encoding bitmap and small preview. A 4096 square can need four 64 MiB buffers plus encoder overhead. |
| Fit or Fill as paper | Rendered page asset, with original retained for Undo | Same raster working buffers as edits |
| Lock, description and ordinary transforms | Metadata only | No extra picture decode required |

File size varies with content. The above is the asset payload. The current notebook format also
stores the first insertion in the recovery log, so the database and uncompressed archive can
contain about twice the encoded payload plus history, manifest and thumbnails. ZIP compression
and SQLite allocation change the actual file delta. Deduplication compares encoded bytes inside
one notebook. Changing quality or re-encoding on another platform may produce different bytes.

Shared input limits are 32 files, 32 MiB per file, 48 MiB combined normalised picture bytes,
100 megapixels and 65,535 px per source dimension. Expanded shared notebook archives are
limited to 64 MiB and 10,000 entries. PDF insertion supports up to 5,000 background pages.
Normal picture cache eviction starts at 128 MiB. Large assets and log frames are read from
SQLite in 512 KiB chunks. Existing notebook data is never purged to meet an import limit.

## Tablet checklist

Use a dummy notebook and a non-personal photo. Check only the changed screens. No screenshots
are needed. Repeat a step at a different zoom only if placement looks wrong.

- [ ] Copy ink and paste in Insert. Copy text in another app, then paste here. Expect the text,
  never the old ink. Repeat with a copied picture. Hold an empty area with finger drawing off.
- [ ] In split screen drag two pictures from Files to a visible page. Check highlight, offset,
  selection and single Undo/Redo. Drop near a page edge, then on the library.
- [ ] Share a rotated photo and a transparent PNG from Gallery. Try Files > Open with and
  Share with a PDF and a notebook, including cold start and while a dialog is open.
  Try a corrupt file alongside a good one. Expect a named error and the good picture.
- [ ] Add PDF pages 1 and 3–4 at the start and end. Search or select text. Check existing ink,
  thumbnails, Undo, Redo, reopening, export and restore. Copy a PDF page from another notebook.
- [ ] Take a photo on this page, then on a new page. Cancel another capture. Verify orientation
  and that returning from the camera still targets the right notebook after activity recreation.
- [ ] Scan gate only. This build should have no Scan command. Use Take photo > Crop > Corners.
  Before enabling a scanner in a future build, confirm free terms and complete a multi-page scan
  in airplane mode on this tablet after the first download.
- [ ] Use a stylus on each crop corner and edge, freeform, ratios, turn and straighten. Check that
  no ink appears under the editor. Try Document, opacity, Reset, Cancel, Done, Undo and Redo.
  Lock and lasso, unlock with Picture, try Fit and Fill, then check the description and reopen.
- [ ] Insert the same image twice. Check the page total stays fixed. Add different large pictures
  until the limit message appears. Check dark paper and transparent areas in PNG and PDF exports.
