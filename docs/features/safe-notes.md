# Your notes are safe

Spec written before the code, 24 December 2026. The user chose "Make it solid": people trust a notes app only when it never loses a line.

## What the best offer
OneNote and Notability save without being asked and show a small sync state. Goodnotes has automatic backup to a folder and says when it last ran. Few tell what is wrong when saving fails, and hardly any can prove that a backup works.

## What was wrong
- **A failed save was not tried again.** `NotebookSession` told of it once, had already forgotten which pages were unsaved, and closing the notebook then lost them (disk full, disk error).
- After a crash nothing was written down, the app started in the library, and nobody learned why.
- Backup, sync and saving each said something somewhere; nobody could see at a glance whether the notes are safe.

## What we build
### 1. Saving that does not give up
- Every write is a step that happens whole or not at all. When the disk refuses, the same step is tried again (after 1, 2, 5, 10, then every 15 seconds) and all later ones wait in order.
- A mistake that trying again cannot cure (not the disk) is told, its pages count as unsaved again, and the next snapshot writes them.
- While something is unsaved a quiet bar over the page says so and why ("The disk is full. Free some space; Anotelly keeps trying."). It leaves by itself when all is written.
- Closing the notebook or the window with unsaved changes asks first.

### 2. After a crash
- A small report is written to the device: app version, system, the kind of error, where in the program, and the last actions by name ("undo", "web"). **Never** note text, titles, file names, addresses or keys. **Nothing is sent**; the user can read, copy or delete it.
- What is still waiting is written before the app ends (5 seconds at most).
- Windows asks "Open again"; the app then starts with the same notebook on the same page. On Android the next start does so.
- Not when the same notebook just failed twice within a minute: then the library opens and says so.

### 3. The screen "Are my notes safe?" (Settings, first entry; also behind the backup line on the home screen)
One line on top in words, then a row each, green or amber, with the one thing to do about it:
- **Saving:** last saved when; or what is wrong.
- **Backup:** how old the last one is; back up now; switch the daily one on.
- **Does the backup work?** Opens the newest automatic backup, reads every notebook in it as a restore would, and tells how many are in it and which have changed since. Changes nothing.
- **Health of the library:** reads every notebook, page by page, and the database's own check. Damaged pages are rebuilt from the history where that is possible.
- **Other devices:** last sync.
- **Space on the device.**

Simple on top, the details of each row behind it (Advanced: the report, the check's full list).

## Later, and why
- Sending reports to us: needs a server, consent and the privacy policy.
- A backup straight into a cloud account: the folder of any cloud program already works.

## As built (24 December 2026)
`NotebookSession` (`trouble`, `savedAt`), `StorageTrouble.kt`, `SaveTrouble.kt`; `CrashGuard.kt`, `CrashFile.kt`, Windows `Crashes.kt`, Android `AppGraph.watch`; `SafetySettings.kt`, `LibraryCheck.kt`, `testNewestArchive`. Tests: `SavingTroubleTest` (a database that refuses in the middle of a write, and one that is really full), `CrashGuardTest`, `LibraryCheckTest`, `SafetyTest`.

## What is still shallow
- **No real crash and no full disk was tried in the running app**, on neither platform; the parts are tested one by one. "Open again" works only in the installed Windows program.
- A crash inside Windows' or the graphics driver's own code ends the program without a report.
- "Does the backup work?" tries automatic backups only. A backup made by hand is checked when it is written, and when it is opened for a restore.
- Locked notebooks are sealed, so the health check leaves them out.
- When SQLite undoes a write by itself it does not say why; the free space then decides whether "disk full" is said.
- The words of this screen are English only so far.
