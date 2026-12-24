# Anotelly

**[Download the app](https://mayan-124.github.io/anotelly-download/)** (Android and Windows).


Anotelly is a local handwriting notebook for Android tablets and Windows, including Windows pen tablets. It supports ink, typed text, images, PDF annotations, flashcards and page templates. Desk is the only layout on both platforms. Its tool shelf position and left-handed controls are configurable in Settings.

## Build and run

Use PowerShell at the checkout root with Git, a JDK supporting Java 17 bytecode, the Gradle wrapper distribution and dependencies already cached, and the Android SDK configured through the ignored local.properties file. The Android build uses SDK 37.2 and targets devices from API 26. Keep the short temporary folder used by scripts/gw.ps1 writable. The offline switch also disables Android SDK downloads. A missing wrapper distribution must be provisioned before using these commands.

~~~powershell
$env:ANOTELLY_OFFLINE = '1'
.\scripts\run-windows.ps1
~~~

For Android, use a connected test device with USB debugging authorized and the SDK platform tools on PATH. The install command updates the debug package and preserves its data. Use an isolated test profile.

~~~powershell
$env:ANOTELLY_OFFLINE = '1'
.\scripts\gw.ps1 :app-android:assembleDebug -Pandroid.builder.sdkDownload=false
adb devices
adb install -r app-android\build\outputs\apk\debug\app-android-debug.apk
adb shell am start -n app.anotelly.android/.MainActivity
~~~

## Tests

Run the changed modules during development. Full includes Android host tests, debug assembly, lint and Windows tests. SkipSelfTest avoids desktop input. The last command below drives the mouse through Desk. Run it only with permission and an unattended test desktop.

~~~powershell
$env:ANOTELLY_OFFLINE = '1'
.\scripts\test.ps1 core-storage core-ui
.\scripts\test.ps1 -Full -SkipSelfTest
.\scripts\test.ps1 -Full
~~~

## Source map

| Directory | Responsibility |
| --- | --- |
| core-model | Notebook state, operations, page geometry and formats |
| core-ink | Drawing engine and local recognition interfaces |
| core-storage | SQLDelight persistence, archives, restore and search cache |
| core-ui | Shared Compose screens, view state and editing commands |
| app-android | Activity, platform rendering, document providers and print |
| app-windows | Desktop shell, local files, PDFBox and printing |
| scripts and docs | Build entry points, specifications and verification reports |

## Recovery and privacy

- Export a whole editable notebook as .anote. PDF, PNG and typed text can be limited to selected pages. Typed text omits unconverted ink. A PDF cover only obscures the original visually. Never use it for redaction.
- Back up the library from Settings. Review conflicts before replacing anything. Backups include Trash. Older readers may show those notebooks as active. Test restoration on an isolated profile before discarding the original.
- Trash defaults to 30 days. Its contents still use space. Choose Never before shortening retention if you need to review old items. Permanent deletion cannot recall previously exported files.
- Scheduled backup starts off. Choose a local, non-project folder to enable checks while the library is open. Daily and seven verified copies are the defaults. Closing the app stops checks. Providers may keep copies outside the device.
- Notebook files, local search data, temporary exports and backups can contain readable private content. Keep them out of Git. Share only reviewed pages. Windows opens Explorer for Share. Android grants the selected receiving app read access. Use dummy data for tests and screenshots.
- No account is needed. Recognition model availability depends on the platform. Keep downloads disabled during offline verification.

See [feature notes](docs/features/) and [third-party licences](LICENSES.md).

## Licence

Copyright (C) 2026 mayan-124

Anotelly is free software under the GNU General Public License, version 3 or (at your option) any later version. See [LICENSE](LICENSE). It comes with no warranty.

Additional permission under section 7 of the GPL: you may combine Anotelly with Google ML Kit, Google Play services and the other libraries listed in LICENSES.md that are not GPL-compatible, and give out the result, without their code having to be under the GPL.

Fonts, icons, 3D models, handwriting data and libraries keep their own licences (LICENSES.md).
