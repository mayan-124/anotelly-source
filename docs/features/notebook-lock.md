# Notebook lock

Written 23 December 2026, before the code.

## What the best apps offer
Notability and Samsung Notes: password or fingerprint. Apple Notes: locked notes are encrypted. Most others only hide.

## What we build
Real encryption, not a hidden flag. One passcode for all locked notebooks. Locking replaces the notebook's stored data with one AES-256 sealed block and wipes the readable copy;
the shelf shows a locked cover, without preview, pages or tags. Opening asks for the passcode (or fingerprint on Android), unseals, and seals again when the notebook closes,
after a chosen time in the background, and at the next start if the app died. Five wrong tries wait 30 seconds, doubling. Change passcode. Backups hold the sealed block.

A forgotten passcode cannot be recovered. The app says so before the first lock and asks for a confirmation.

## How
A random key seals the notebooks. The passcode, through PBKDF2 with 310,000 rounds and a random salt, seals that key. Android's Keystore holds another sealed copy for the fingerprint.

## Left for later
Windows Hello, locking a folder, hiding a locked notebook's title.

## What is still shallow

Written after building, 23 December 2026, and checked then by automated tests and pictures of the screens.
On 24 December 2026 locking, a wrong and the right passcode, and no screenshots while open were tried on a tablet. The fingerprint was not.

- Checked by tests, not by an outside security expert. Do not advertise it as proven protection before a review.
- While a locked notebook is open its pages lie readable in the app's database, as for every notebook; they are encrypted when it closes, or at the next start after a crash.
- Titles, folders and tags of locked notebooks stay readable. Copies made before locking (exports, backups) are not changed.
- Forgotten passcode: the notes are lost, on purpose. Windows Hello is not used. The Android fingerprint path was not tried on a device.
- After fast flash storage has rewritten blocks, old readable remains outside the app's reach cannot be ruled out.
