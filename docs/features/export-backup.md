# Range export, reviewed text and library backup

Share should keep familiar PDF, PNG and .anote actions. Validate positive one-based page numbers and inclusive ranges before writing. Preserve document order. Export reviewed inktext and text boxes without running recognition silently. Warn that other ink stays in the notebook. Never change source pages.

Extend Backup and NotebookArchive. Validate every archive entry and referenced asset before writing. Reject duplicate IDs, damaged or incomplete notebooks and unsafe paths. Preview counts and conflicts. Default to keeping current notebooks. Only replace explicitly approved conflicts. Treat settings as a separate opt-in allowlist and exclude local paths, credentials, dictionaries, recognition samples and indexes. Preserve earlier backup readability.

Stage PDF files and database operations with rollback and recovery on interruption. A single SQL transaction alone does not roll back PDF writes. Test old backups, conflicts, malformed or interrupted writes, lack of space, settings isolation, Android and Windows round trips and unaffected data. Defer destructive restore changes until both file and database recovery are verified.

Use the familiar page selection of print dialogs and the separate editable notebook and flattened export choices common to Goodnotes. Blank selects everything. A comma list can mix one-based pages and inclusive ranges. Review optional conflicts in Settings. A second confirmation lists selected replacements. Preferences start unchecked.

## What is still shallow

The library shortcut exports whole books. Editor ranges apply to PDF, PNG and text. Text follows approximate reading order and omits page images, unconverted ink and embedded PDF text. The temporary archive and one decoded book need free space. An outer entry over 512 MiB is rejected. File creation never overwrites existing PDFs. A crash can leave an unreferenced file. Replacing a PDF notebook assigns a new ID and retains the old PDF on disk. Legacy indexes cannot reveal a completely absent notebook. Test physical power loss, Android storage providers and full device interchange before relying on restore as the only recovery path.

## December finish specification

Use the same ranges as print dialogs in every shelf menu. Blank exports all, malformed input blocks flattened formats. Keep editable archives whole. Align overlapping typed and reviewed boxes into rows in page space and order each row left to right. Verify reversed input, unequal heights and original content.

Like OneNote links, references should survive replacement. Keep IDs and journal only explicitly selected files in local settings. Move the previous PDF aside, sync new bytes and mark commit in the same transaction as notebook rows. Recover at startup or before another restore. Reject occupied unrelated destinations. Test failed writes, restart before and after commit, duplicate IDs, generated legacy archives and both platform fixtures. Never guess ownership of historical orphans.

## What is still shallow after batch 1

Both library and editor now accept the same ranges. The journal preserves IDs and recovers interrupted PDF swaps at startup. Historical unowned files remain untouched. Physical power loss, provider failures, cross-process writers and very large PDFs remain unverified. Reading order uses row overlap, without document column inference.

## Restore preview and Trash (follow-up to 652f2f0)

What other apps do: OneNote and Goodnotes keep deleted items in a bin with an explicit "move back" action, and file tools such as Explorer ask per name clash whether to replace or skip, with skipping harmless. We combine both in the preview.

Every notebook in a backup is matched by its ID against this device and shown in one group:

| Group | Choices (default first) | Effect |
|---|---|---|
| In Trash on this device | Skip; Restore from Trash; Replace Trash copy | Skip changes nothing. Restore from Trash moves this device's copy back to the library without reading the backup version. Replace overwrites the Trash copy with the backup version; it stays in Trash and its retention period starts again, so it cannot expire at once. |
| Already in your library | Keep mine; Replace with backup | Replace overwrites the copy and keeps it in the library, even if it was in Trash when backed up. |
| Not on this device | (always added) | Includes permanently deleted notebooks. One that was in Trash when backed up returns to Trash, and the preview says so. |

Rules:
- Nothing on this device changes without a choice. Choices are never saved; each preview starts at the defaults.
- Replacing needs a second confirmation that lists each copy and whether it is in the library or in Trash.
- Restore is disabled when nothing would change.
- IDs never change. Restore from Trash on its own creates no folders from the backup; otherwise missing backup folders are added as before.
- If a notebook is added, edited, trashed or taken out of Trash after the preview, restore stops and asks for the backup again.
- Database rows and Trash state change in one transaction; PDF files use the restore journal, so a failure or interruption leaves the earlier copies.
- Undo: Restore from Trash can be undone by deleting again. Replacing cannot be undone.
- Keyboard: Tab and Space select choices, Esc or Back cancels. The dialog is the same on Android, Windows and every layout.
- Old backups without a Trash list restore as before, with no notebook marked as trashed in the backup.

## What is still shallow after the Trash choices

No bulk "apply to all" control. The preview does not compare edit dates or page counts of the two versions. A library notebook cannot be moved to Trash, or added as a second copy, from this dialog. Android was not checked on a device.

### Preview wording, edit dates and Apply to all (follow-up to 01b77a2)

- Preferences are listed by plain names (Theme, Dark paper in dark mode, Paper for new notebooks). A key without a name reads "Other app preference"; keys are never shown.
- Every notebook shows when the backup copy was last edited, and for one already here, when this device's copy was, with "Backup is newer", "Library is newer" or "Same". The hint never changes the choice; Skip / Keep mine stays the default.
- With two or more notebooks already here, Apply to all offers Restore from Trash, Replace and Skip. Nothing is preselected. Each action sets only the notebooks it fits and never one that was tapped by hand, including a hand-picked default. Replacing still asks for confirmation.
- Still shallow: dates come from each device's clock, so a wrong clock can mislead the hint. "Same" means the same edit time, not a content comparison. There is no control to hand a manually set notebook back to Apply to all; cancel and reopen the backup.
