# Updates inside the app

Spec written before the code, 25 December 2026, asked by the user: a notice when a new version is out, and updating from the app.

## What the best apps offer
Desktop apps (Krita, OneNote's desktop builds) check quietly, say when something new is out, download it and restart into it. Phone apps leave this to their store; apps handed out directly download the file and pass it to Android's installer.

## What we build
- Once a day at most, on opening, the app asks GitHub for the newest release of `mayan-124/anotelly-download`. A newer version: a message with **Update**.
- **Update** downloads the file for this device with its progress, checks it against the release's `SHA256SUMS.txt`, and hands it to the installer. Android asks the user to confirm (and, once, to allow installs from Anotelly). Windows saves, closes, installs and opens again.
- Settings > About: **Check for updates**, and the switch **Tell me about new versions** (on; off means the app never asks by itself).
- Only https, only files of that repository. Nothing about the user or the notes is sent.
- No answer or no internet: silent at start; a plain message when the user asked.
- Only in installed release builds (not debug builds, not an app run from the source).

## Left for later
A system notification while the app is closed (needs background work), "skip this version", release notes in the app, differential downloads.

## What is still shallow
- A real update from one published version to the next has not been run on either platform.
- The Windows files are unsigned; the SHA check shows a file arrived whole, not who made it.
- Google Play forbids an app updating itself: a store build must leave this out.
- The new words are in English only.
