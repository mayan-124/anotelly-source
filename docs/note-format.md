# Note file format, version 4

The format Android and Windows share. Code: `core-model` (`format/`, `oplog/`) and
`core-storage` (`NotebookArchive`, `Backup`). Breaking changes bump `formatVersion` and
must ship a `ManifestMigration` with tests (`VersioningTest` shows how).

## Versions

| Version | What changed | Migration |
| --- | --- | --- |
| 1 | First format (phase 2). | — |
| 2 | Batch B: page elements (tape, hidden areas, text, images, stickers), flashcards, assets, new templates and custom paper, tags and favourite; op types 8–12; trailing fields on ops 3 and 6. | `ManifestMigration(1)`: sets `formatVersion` to 2. Every new field has a default, so a v1 file reads as a v2 file with no elements. |
| 3 | Brush engine: stamp-brush strokes (`stamp.*` brush ids, stroke extension 2). **Only a notebook that contains a stamp stroke is written as 3** (`NoteFormat.versionFor`); every other notebook is still written as 2, so it keeps opening in apps that read version 2. | `ManifestMigration(2)`: sets `formatVersion` to 3. The new data is in the stroke blobs and the log; the manifest does not change. |
| 4 | Handwriting to text: `inktext` page elements and their outline assets; stroke extension 4 (start time). **Only a notebook that contains an `inktext` element is written as 4**; others are still written as 2 or 3. | `ManifestMigration(3)`: sets `formatVersion` to 4. Every new field is optional. |

An app that reads up to version 3 (Windows 1.4 and older) refuses a notebook with converted text
rather than dropping it.

A version 1 reader refuses version 2 files (`UnsupportedFormatVersionException`) rather than
loading them and dropping the new data on its next save. In the same way a version 2 reader
(Windows 1.2) refuses a notebook with stamp strokes: it would draw them as pens and, on its next
snapshot, drop their preset data (it does not keep stroke extensions it does not know).

## Units

Page units are PDF points (1/72 inch). A4 = 595 × 842, Letter = 612 × 792. Stored values
are quantised: positions 1/100 unit, pressure 1/10000 (raw, 0–1, before any pressure
curve), tilt and azimuth 1/10000 rad, time in whole ms from the stroke start.

## Notebook file (`.anote`, a zip)

| Entry | Content |
| --- | --- |
| `manifest.json` | `formatVersion`, `id`, `title`, `createdAt`, `modifiedAt`, `pageWidth`, `pageHeight`, `defaultTemplate`, `folderId?`, `pdf? {file, pageCount}`, `pages [{id, template, width, height, pdfPageIndex?, elements?, background?}]`; v2 also `cards?`, `assets? [{id, mime}]`, `defaultBackground?`, `tags?`, `favorite?` |
| `assets/<assetId>` | v2: the bytes of each asset the manifest lists (PNG or JPEG) |
| `pages/<pageId>.strokes` | Stroke blob for that page (snapshot) |
| `oplog.bin` | The full operation log |
| `background.pdf` | PDF background, when `pdf` is set |

Readers ignore unknown JSON fields, unknown zip entries, unknown templates (read as
`blank`) and unknown brush ids (drawn as `pen`).

Templates (`template`): `blank`, `lined`, `grid`, `dotted`; v2 adds `cornell`, `planner`,
`music`, `graph` (their lines come from `core-model` `TemplateGeometry`, so the screen and
every export match) and `custom`: the page's `background` asset is the paper, scaled to the
page. Imported PDFs are stored as an image of their first page.

Brush ids: `pen`, `fountain`, `pencil`, `marker`, `highlighter`; batch B adds `ballpoint`,
`brush` and `calligraphy` (flat nib). They need no format change: a version 1 reader draws
unknown ids as `pen`. A pen's opacity is the stroke colour's alpha.

Stamp brushes (format 3): `stamp.round`, `stamp.pencil`, `stamp.chalk`, `stamp.paint`,
`stamp.airbrush`, `stamp.inkwash`. Any id starting with `stamp.` is a stamp brush; an unknown
one draws with the round brush's preset. For a stamp stroke, `baseWidth` is the dab diameter at
full pressure and the colour's alpha is the pen's concentration; the rest of the look is the
preset in extension 2. Dabs are never stored: they are placed again from the points.

## Assets (v2)

Files stored in a notebook: images for image elements and custom paper. Added by op 12 with
their bytes, so the log alone can rebuild them. The snapshot lists them in the manifest
`assets` (`id`, `mime`) and stores the bytes in the `asset` table (database schema 2) and in
`.anote` files as `assets/<id>`. A listed asset whose bytes are missing counts as damage and
the notebook is rebuilt from the log. Assets are never changed or removed by an edit; an
asset no page uses any more is harmless and stays.

## Page elements (v2)

Things on a page that are not ink, in drawing order, stored in the manifest under each page's
`elements` and changed by op types 8 and 9. Each element is a JSON object:

| Field | Meaning |
| --- | --- |
| `id` | Element id (32 hex chars). |
| `kind` | `tape`, `mask` (hidden area), `text`, `image`, `sticker` or (v4) `inktext`. Unknown kinds are kept and not drawn. |
| `x`, `y`, `w`, `h` | Box in page units, before rotation. |
| `rotation` | Radians about the box centre (default 0). |
| `color` | ARGB int: tape colour, text colour, sticker tint (default 0). |
| `text`, `fontSize` | Text box content and size in page units. |
| `assetId` | Image elements: the notebook asset with the picture. |
| `name` | Sticker elements: which built-in sticker. |

Defaults are omitted when written; unknown fields are ignored when read. Tape and hidden areas
are drawn over the ink, text, images and stickers under it. Whether a tape is lifted or a hidden
area uncovered is not stored: it is per session.

## Converted handwriting (`inktext`, v4)

One element per converted word. It also uses `x`, `y`, `w`, `h`, `rotation`, `color`, `text` (the
word) and `fontSize`.

| Field | Meaning |
| --- | --- |
| `strokeIds` | The ink it stands for. The strokes stay on the page, hidden while the element is drawn. |
| `outlineAsset` | Asset with the glyph outlines (below). Everything is drawn from this, never from a font. |
| `font` | `{family, style}`, for retyping. |
| `layout` | `{baseline, stretch}`: baseline from the box top, and the horizontal stretch used. |
| `lang` | Language tag it was recognised with. |
| `alternates` | The recogniser's other guesses. |
| `textVersion` | 1. |

If the outline is missing or damaged, or none of the strokes exist, the element is not drawn and
any ink shows.

Outline asset (mime `application/x-anotelly-outline`):

```
outline := "ANOP" | version u8 (=1) | width f32 LE | height f32 LE | count varuint | command*
command := verb u8 (0 move, 1 line, 2 quadratic, 3 cubic, 4 close) | f32 LE x (2, 2, 4, 6, 0)
```

Coordinates are in box units; the outline is scaled from (`width`, `height`) to the element's
box and filled with the non-zero rule.

## Flashcards (v2)

The manifest's `cards` array, changed by op types 10 and 11. Each card is a JSON object:

| Field | Meaning |
| --- | --- |
| `id`, `createdAt` | Card id; creation time (epoch ms). |
| `front`, `back` | `{pageId, x, y, w, h}`: page regions in page units. |
| `due` | Epoch ms when the card is next due (0 = new, due now). |
| `intervalDays`, `ease` | Spaced-repetition state (SM-2 variant, `core-model` `Srs`). Ease 1.3–3.0, default 2.5. |
| `reps`, `lapses` | Correct answers in a row; times a learned card was forgotten. |
| `reviews`, `correct`, `lastReviewed` | Totals for the stats panel. |

A review rewrites the card with `putCard`. Reviews are logged like any edit but are not undo
steps. A card whose page was deleted is kept (its regions show "page deleted").

## Stroke blob

```
blob    := "ANSK" | blobVersion u8 (=1) | flags u8 | count varuint | record*
record  := length varuint | body | crc32(body) int32 LE
body    := id str | brushId str | colorArgb int32 LE | baseWidth float32 LE
           | pointCount varuint | point* | extension*
point   := zigzag varint deltas of x, y, pressure, tilt, azimuth, time
extension := tag varuint | length varuint | bytes        (skip unknown tags)
str     := length varuint | UTF-8 bytes
```

A record with a bad CRC is skipped; the rest of the page still loads.

Stroke extensions:

| Tag | Name | Body | Since |
| --- | --- | --- | --- |
| 1 | Pen feel | sensitivity, curve, tilt, tip: float32 LE each (16 bytes) | batch C |
| 2 | Stamp preset | see below | format 3 |
| 3 | Ink pen preset | version varuint, paramCount varuint, (key varuint, value float32 LE) × paramCount | pen types (Windows 1.4) |
| 4 | Start time | int64 LE: epoch ms when the pen went down. Written only when known. | handwriting to text |

Highlighter tip uses optional extension tag 5 with a one-byte payload. Chisel uses 1 and square uses 2.
Legacy strokes without this tag decode as round (0). Round strokes omit the tag on save.
Unknown codes fall back to round. Older readers skip tag 5 and can lose the tip choice on resave.
The same migration applies to stroke records in snapshots and the edit log.

Start time needs no format version change: a reader that does not know tag 4 skips it. It does
drop it if it saves the stroke again; the stroke itself is unchanged.

Pen feel is written only when it differs from the default (1, 1, 0, 1). Readers clamp the
values to their ranges (sensitivity 0–1.5, curve 0.4–2.5, tilt 0–1, tip 0.1–1). A reader that
does not know tag 1 skips it and draws the stroke with the default feel, so no format version
change was needed. The same stroke body is embedded in the operation log, so undo history
keeps the feel too.

Stamp preset (tag 2), written for every stamp stroke:

```
stamp := name str | version varuint | seed int64 LE (low int32 first) | flags u8
         | frame: a b c d tx ty, float32 LE each                if flags & 1
         | start: rng int64 LE, toNext speed dirX dirY travel float32 LE   if flags & 2
         | paramCount varuint | (key varuint | value float32 LE) * paramCount
         | later fields (ignored)
```

| Field | Meaning |
| --- | --- |
| `name` | The preset's name as the user saw it ("Graphite pencil", "My chalk"). Display only. |
| `version` | Version of the built-in preset for this brush id. Every shipped version stays in `core-ink` `StampPresets` forever, so tuning a preset later never restyles old strokes. A version newer than the reader knows falls back to the newest it knows. |
| `seed` | Random seed of the dab placement (jitter, scatter, angles). Taken from the stroke id (64-bit FNV-1a of its characters) when the stroke is made, then kept when the stroke gets a new id (moved, recoloured, cut). |
| `frame` | Maps today's page position of the stroke back to where it was drawn. The lasso composes it with the inverse of each move, scale or rotation, so the paper grain, tip angle, speeds and spacing floor follow the stroke and it looks the same after the edit. Absent = identity. Singular or non-finite frames read as identity. |
| `start` | Only on a piece of a partly erased or lasso-cut stroke: the dab placement state at the piece's first point (random state, distance to the next dab, smoothed speed, direction, distance travelled), so the piece keeps exactly the dabs it had. Negative or non-finite values drop it. |
| params | The user's changes to the built-in preset, by stable parameter key (`core-ink` `StampParam`: 1 hardness, 2 spacing, 3 flow, 4 opacity cap, 5 scatter, 6 size jitter, 7 flow jitter, 8 tip angle, 9 angle jitter, 10 tip follows the stroke, 11 roundness, 12 tilt flattening, 13 grain strength, 14 grain cell size, 15 pressure fills grain, 16 pressure curve, 17 fast speed, 18 speed smoothing, 19–21 size dynamics on pressure / speed / tilt, 22–24 flow dynamics, 25–27 scatter dynamics, 28 tip shape code, 29 streaks, 30 streak length). Unknown keys are skipped; values are clamped to each parameter's range. Keys are never renumbered. |

A stamp stroke without tag 2 (its data was lost) draws with version 1 of its preset and a seed
from its id, so it too never changes again. A damaged tag 2 drops only the preset data, never
the stroke.

## Operation log

```
log    := "ANOL" | logVersion u8 (=1) | frame*
frame  := length varuint | entry | crc32(entry) int32 LE
entry  := opType u8 | deviceId str | counter varulong | timestampMs varulong | body
```

| opType | Operation | Body |
| --- | --- | --- |
| 1 | addStroke | pageId str, stroke body length varuint, stroke body; trailing (undo history): index+1 varuint, 0 = on top of the page's drawing order |
| 2 | eraseStroke | pageId str, strokeId str |
| 3 | addPage | pageId, template str, width f32, height f32, pdfPageIndex zigzag (−1 = none), index varuint; v2 trailing: background (hasValue u8, str?) |
| 4 | movePage | pageId str, toIndex varuint |
| 5 | deletePage | pageId str |
| 6 | setPageTemplate | pageId str, template str; v2 trailing: background (hasValue u8, str?) |
| 7 | editMeta | key str, hasValue u8, value str? — keys `title`, `defaultTemplate`, `folderId`, `pageSize` ("WxH"), `pdf` ("pageCount:file"); v2: `defaultBackground` (asset id), `tags` (one per line), `favorite` ("1" or none) |
| 8 | putElement (v2) | pageId str, element JSON str. Adds the element, or replaces the one with the same id in place. |
| 9 | removeElement (v2) | pageId str, elementId str |
| 10 | putCard (v2) | card JSON str. Adds the card, or replaces the one with the same id. |
| 11 | removeCard (v2) | cardId str |
| 12 | putAsset (v2) | assetId str, mime str, length varuint, bytes |
| 13 | historyMark | action u8 (0 step, 1 undo, 2 redo, 3 clear), kind str, label str, count varuint, inverseCount varuint, then per inverse operation: opType u8, length varuint, body (as above, without the entry header) |

History marks (op type 13) carry no page change; they follow the `count` operations of one undo
step (action 0, with the operations that undo it in the body), one undo (1) or one redo (2), so
the undo and redo stacks can be rebuilt when the notebook is opened again. Action 3 forgets
everything before it. The forward operations of a step are the `count` log entries just before
its mark. `kind` is one of `stroke erase move paste style text object page notebook card other`
(unknown values read as `other`). Operations with no mark, such as flashcard reviews, are not
steps. Readers that do not know the type keep it as an unknown operation and ignore it, so the
format version did not change.

Undo of `putElement` is the previous element (or `removeElement`); undo of `deletePage` also
puts the page's elements back. Moving, scaling, rotating or recolouring strokes with the lasso is
written as `eraseStroke` + `addStroke` with a new id per stroke, so it needs no new op type.
Stamp strokes keep their look through this because the seed, frame and start state travel in
extension 2.

Unknown op types are kept and ignored on replay. Bytes after a known body are ignored
(room for new fields). A frame cut short by a crash or with a bad CRC is dropped.

Page state is the log replayed in order; the manifest and blobs are a snapshot for fast
loading. Replay is idempotent (adding an existing id, erasing a missing one: no-op). Undo
appends inverse operations; nothing is ever removed from the log. `deviceId` + `counter`
identify each edit for future sync.

## Database (working store)

Not part of the file format, but versioned too: SQLDelight migrations in
`core-storage/src/commonMain/sqldelight/.../db/<n>.sqm` take schema n to n + 1 and run when an
older database is opened (both drivers use `PRAGMA user_version`). Schema 2 adds the `asset`
table. Schema 3 adds `folder.parent_id` (nested folders), and `notebook.tags`, `favorite`
(copies of the notebook's meta for the library) and `opened_at` (this device only, for
"Recent"). `BatchBStorageTest` turns a new database back into schema 1 and reopens it.

## Backup file (zip)

`backup.json` (`backupVersion`, `formatVersion`, `folders [{id, name, parentId?}]`) and
`notebooks/<id>.anote` for each notebook. `parentId` (batch B) is ignored by older readers,
which restore every folder at the top level.

## Ink pens (stroke extension 3)

Strokes with the brush ids `ink.ballpoint`, `ink.fountain` and `ink.pen` (pen types, Windows
1.4) carry extension 3: the built-in preset version and the user's Advanced values by key
(core-ink `InkParam`). Unknown keys are skipped by the reader; an unknown newer version draws
with the newest version the reader knows.

**No format version change.** A reader that does not know `ink.*` (Windows 1.3 and older)
draws such strokes as its plain pen and skips extension 3. If that older app then saves the
notebook it drops extension 3, and the stroke later draws with preset version 1 and no
Advanced changes (its id, points, colour and width are kept). This was chosen over a format
bump because every notebook written after the update contains ink-pen strokes, so a bump
would lock every new notebook out of the previous app.
