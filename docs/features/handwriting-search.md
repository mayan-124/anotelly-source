# Handwriting search

Use Find.dc.html as the Desk reference. Extend PDF Find with Notebook and Page scopes and a strip of matching pages. Preserve title search and PDF case, whole-word and next/previous behavior. Ctrl+F opens Find, Enter navigates, Escape closes. Expose progress, incomplete results, engine availability and a rebuild action. Highlight only live matches at their page bounds across zoom and rotations.

## Independent steps

1. Derive local records from visible handwriting and live text. Each entry includes notebook and page identity, revision, language, rectangle, chosen word and alternatives. Search exact words first, then alternatives, then conservative edit distance for long words. Deduplicate repeated candidates for one source. Never index hidden source ink twice.
2. Replace whole page records atomically. Cancel stale work on deletion, edits, moves, undo, imports and restore. Reorder by live page order. On locale or recognizer change discard dependent records. Use bounded background processing with cancellation and battery-aware throttling. A cache must be disposable and excluded from backups. A failed build must not change a notebook.
3. Integrate Find and library search on both platforms. Test missing models, corruption, edits while indexing, deletion, duplicated pages, interrupted indexing and library navigation. Measure initial build, incremental latency, bytes, p50 and p95 cold and warm lookup on a fixed dummy library. Target warm p95 below 200 ms. No external OCR, network or pen input work.

## Restart and failure contract

Use a private disposable cache outside notebook storage and exports. Key each page by book and page, version the reader, hash ordered stroke contents and all reading options including dictionary and language. Store only derived words, alternatives and rectangles with an integrity digest. Never cache typed text or source samples. Bound file sizes and page count. Use temporary writes and replacement. Missing, truncated, corrupt, incompatible or inaccessible cache entries are misses. Rebuild from visible ink on demand. Reset invalidates both layers. Test process recreation, same-ID content changes, book isolation, corruption, reset, unavailable storage and power saving. No change to notebook format or migration. Repeated full non-mouse runs must execute actual Windows tests and stop on any worker crash.

## What is still shallow

Disk entries are unencrypted local derived text in ink-search under Android cacheDir or Windows app home. The app can evict or rebuild them. Old pages can remain on disk until eviction or Rebuild, but only live pages are queried. No idle scheduler or model-version discovery. Reader namespaces require a manual bump for incompatible changes. A failed or interrupted clear may leave files behind. No tablet, power, physical interruption or live library restart measurements. See progress-features-C.md.

## December finish specification

Like OneNote Find, publish partial results, sorting exact matches before alternatives and one-edit matches across pages. Keep the selected hit stable. Match consecutive terms in spatial reading order and exclude hidden backing ink. Start pre-indexing after five quiet seconds in Library, one page at a time. Stop on navigation, search or power conservation. Test phrase rectangles, rank, cancellation, disk size and dummy query timings. No new recognition model.

## What is still shallow after batch 2

Library inactivity is based on refresh and navigation. Scrolling alone does not reset the delay. Battery transitions, installed recognizers and physical responsiveness remain unmeasured. Find keeps the selected hit when earlier-ranked results arrive. Phrase matching uses consecutive spatial words and caps token windows at 64.
