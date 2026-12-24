
## December finish specification

Like local notebook backup in OneNote, opt in by selecting a folder. Use the existing whole-library ZIP and allowlist. Default daily and seven copies. Support weekly and alternate retention, disable, last result, and retry after failure. Phase 1 checks while the library is open and catches up after restart. Skip power conservation. Phase 2 would use OS scheduling while closed after separate tests of concurrent access and device permissions. Never overwrite a previous backup. Only retire recorded outputs after verifying the new archive. Test missing folders, interruption, low space, legacy restore, unowned files and cancellation. Avoid new dependencies and repository destinations.

## What is still shallow after batch 2

Library-open scheduling only. Daily or weekly with 3, 7, 14 or 30 copies. A process kill may leave a partial untracked file. Previous verified copies survive. Changing folders leaves copies behind. Windows refuses Git ancestors. Android providers hide filesystem ancestry, so choose a non-project local tree. Verify provider write and revoke behavior on device. No closed-app task or exact-time guarantee.

## Backup age

Keep library-open scheduling and Explorer sharing. Show the age of the most recent successful whole-library backup in Settings and all library layouts. Use elapsed days and a quiet text reminder only after seven days. Read prior automatic timestamps when available. Earlier manual dates are unknown. A failed write, folder change or individual export must not advance the age. Keep status local and independent of the automatic schedule. Test unknown, today, singular, threshold, failure and retention across folder changes. No OS service or notifications.

### What is still shallow

ScheduleTest.backupAgeUsesOnlySuccessfulWritesAndRemindsAfterSevenDays covers the display threshold, prior automatic dates, failed writes and resetting the scheduling timestamp. Fast core-ui and app-windows passed. Earlier manual dates cannot be reconstructed. The age is based on the local clock and completed writes. It does not verify continued access to the destination. Android build and physical display checks pending for this follow-up.
