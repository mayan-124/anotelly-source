# Android release build

## What it does
- The release build removes unused code and pictures (R8, `app-android/proguard-rules.pro`).
- `-PsplitApks` makes one file per processor type, so a tablet downloads only its own.
- It is signed when `keystore.properties` exists in the project's root. Without it the build still works, unsigned.

| File | Size (24 December 2026) |
|---|---|
| Debug, all processors in one | 107 MB |
| Release, arm64-v8a (nearly every tablet) | 51 MB |
| Release, armeabi-v7a | 44 MB |
| Release, x86_64 | 54 MB |

## Making the key (only the owner does this)
1. `keytool -genkeypair -v -keystore anotelly.jks -alias anotelly -keyalg RSA -keysize 4096 -validity 10000`
2. Keep the file and its password in a safe place outside the project. Without them no update can ever be installed over the app.
3. Write `keystore.properties` in the project's root: `storeFile=`, `storePassword=`, `keyAlias=`, `keyPassword=`.

`keystore.properties`, `*.jks` and `*.keystore` are in `.gitignore` and must never be uploaded.

## Building
- For direct installs: `.\scripts\gw.ps1 :app-android:assembleRelease -PsplitApks`
- For Google Play: `.\scripts\gw.ps1 :app-android:bundleRelease` (Play splits it by itself)

## What is still shallow
- The release app ran on a device for the first time on 24 December 2026 (as the separate test app, signed with the debug key): library, writing, live Beautify, menus, Settings, web panel and 3D atlas work. Code reached only by name shows itself only when it runs; the first start had crashed for that reason.
- Second round the same day, with made-up notes only. **Works:** a PDF of 150 pages (import, search, export), a damaged PDF (a message, no crash), a notebook of 1000 pages and 200,000 strokes (opens in 0.3 s), a photo from the camera, recording (also with the app in the background) and playback, sync over the Wi-Fi way with a stand-in for the PC (ink and a PDF both ways, a wrong code refused), locking and opening a notebook, words found in a picture. The study reminder was seen in Android's list of alarms, not the notification itself.
- That round found and mended: a quick flick or pinch (under 0.3 s) sprang back; the sound bar never came up; the picture reader and the handwriting reader could not both start; the import, photo and progress dialogs were white in the dark app; a long PDF export took 1.4 GB of memory and did not end; ink without times was drawn as a dot; the reminder could come two hours late.
- **Still not tried:** a real pen, gliding after a real finger's flick, sync with the real Windows app over real Wi-Fi or through a cloud folder, the notification of a reminder, the fingerprint, downloading ML Kit's languages, a phone call during a recording, a recording with the screen off.
- It was never signed with the owner's own key.
- No crash-name file is stored per version yet. Keep `app-android/build/outputs/mapping/release/mapping.txt` of every version given out.

## Handing it out (public download page)
- The code repository stays private. `release/make-release.ps1` signs the APKs with the owner's key (made on the first run, kept in Documents), gathers them with the Windows installer and, with `-Publish`, puts only the files, `release/README.md`, `release/PRIVACY.md` and `LICENSES.md` in the public repository `anotelly-download`.
- The Strong reader is in: the owner says its data's owners gave permission (24 December 2026). `-PpublicBuild` leaves it out if that changes.
- Still shallow: the signed files were never installed; the Windows installer of this version was never run; an app signed with the debug key cannot be updated by one signed with the owner's key (back up, remove, install, restore).
