# Sync

Written 23 December 2026, before the code. This replaces the decision of 14 December to have no sync: the owner asked for it.

## What the best apps offer
Goodnotes, Notability: their own cloud and account. OneNote: OneDrive. Obsidian: any folder.

## What we build
No account and no server of ours. Two ways, the same rules:
1. **A folder** both devices can see: OneDrive, Google Drive, Dropbox or Syncthing on Windows; on Android any folder the system lets the app open.
2. **Wi-Fi**: the PC shows an address and a pairing code, the tablet connects, everything between them is encrypted.

Every edit is already logged with its device and time. Each device writes only its own files, so two devices never overwrite each other. Merging puts all edits in one order that is the
same everywhere. Nothing is lost when both edited the same notebook: ink from both stays; for a title or a text box the later edit wins; a page deleted on one device
but written on later on the other is kept. Folders, names, deletions to Trash, covers, sound, pictures and PDFs travel too.

It runs when the library opens, after a notebook closes and every few minutes, shows its state, and can be asked for at once. Choose which notebooks stay on this device only.

## Left for later
Live co-writing, sync while the app is closed, locked notebooks (they stay on the device that locked them), settings.

## What is still shallow

Written after building, 23 December 2026, and checked then by automated tests and pictures of the screens.
On 24 December 2026 a real tablet and a stand-in for the PC (the same server code, over the USB cable) exchanged ink and a PDF both ways, and a wrong code was refused. The real Windows app, real Wi-Fi and cloud folders are still not tried.

- Tested between two copies of the app's core on this PC, with conflicts, wrong clocks and half-copied files; not between a real tablet and a PC, nor through a real cloud service.
- Files in a cloud folder are not encrypted by Anotelly: whoever can open the folder can read the notes. Wi-Fi traffic is encrypted.
- A notebook that is open waits until it is closed; there is no live writing together.
- Old change files are never tidied up, so the folder only grows.
- Settings, study plan and locked notebooks are not synced. The Undo history of a notebook ends where changes from another device came in.
- The Wi-Fi address is typed by hand, and the PC must be on with Anotelly open. Many cloud apps on Android do not offer their folders to other apps.
