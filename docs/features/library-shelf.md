# Library shelf

Use the Desk shelf mockup. Continue where you left off opens the most recently opened live book, using existing zoom and page memory. Ready to review presents due counts based on existing scheduling. Keep queries and folder filters independent of shortcuts. Sorting supports recent edits, recently opened and title, with stable tie breaking. Save the sort and optional title-on-cover preferences locally. Add a New notebook tile at shelf end. Reuse the existing paper picker and list unavailable templates.

Test empty libraries, unopened books, duplicate titles, removed recent items, long titles, due counts, persisted settings and create with supported templates. Use asynchronous reads for counts. No notebook mutation on browsing.

Like Goodnotes and OneNote, offer a recent-book shortcut with the main collection. Keep the original order and plain covers by default. Sort and cover labels are optional. Reuse all six existing paper families.

## What is still shallow

Desk only. Due counts are calculated when opened. Empty shelves retain the header creation action. Long titles, deleted recent books, preference reload, keyboard and pen shortcuts, and tablet layout need dedicated checks.

## December finish specification

Refresh due counts against the current clock. Invalidate the cached card schedule on mutation and restore. Check empty, changed and deleted recents, long names, sorting and restart. Avoid keeping full pages or persisting transient counts.

The implementation stores sorted due dates (not time-dependent counts) in the existing local
cache. An authoritative manifest save seeds them in the same transaction when its snapshot
equals the current log head. Clean snapshots can therefore show due counts after restart
without parsing any manifest or reading notebook pages. Older unseeded notebooks, newer
log edits, and invalidated entries still use the existing read/replay path. A counted JVM test
proved zero manifest/page/asset/frame reads for 16 freshly saved dummy notebooks (512 pages),
and one manifest/replay read for a separate notebook with a pending edit at the same clock time.
No cold-shelf wall-clock benchmark or Android device check was run.

## What is still shallow after batch 1

Sorted due dates now survive repeated queries in memory. First lookup after a restart still loads each notebook. Only Desk offers this shortcut. Device truncation and shortcuts need checks.
