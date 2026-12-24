# Third-party dependencies and licences

Rule (from the build plan): only MIT, Apache-2.0 or BSD dependencies. No GPL code.
Two approved exceptions, both for handwriting to text: the Kalam font (SIL OFL 1.1) and Google
ML Kit with the libraries it brings (below).

| Dependency | Version | Licence | Used for |
| --- | --- | --- | --- |
| androidx.graphics:graphics-core | 1.0.4 | Apache-2.0 | Front-buffered live drawing |
| androidx.ink:ink-authoring / brush / geometry / rendering / strokes (Jetpack Ink) | 1.0.0 | Apache-2.0 | Live (wet) ink, brushes, stroke rendering |
| androidx.input:input-motionprediction | 1.0.1 | Apache-2.0 | Predicted points on the live layer |
| androidx.compose (BOM) — ui, foundation, material3 | 2026.12.00 | Apache-2.0 | UI |
| androidx.activity:activity-compose | 1.13.0 | Apache-2.0 | Activity host for Compose |
| androidx.core:core-ktx | 1.19.1 | Apache-2.0 | Kotlin extensions |
| Kotlin standard library | 2.5.0 | Apache-2.0 | Language runtime |
| kotlinx-coroutines (core, android) | 1.11.0 | Apache-2.0 | Background writer, autosave timers |
| kotlinx-serialization-json | 1.13.0 | Apache-2.0 | Notebook manifest JSON |
| SQLDelight runtime + android-driver (app.cash.sqldelight) | 2.4.1 | Apache-2.0 | SQLite storage (Android) |
| SQLDelight sqlite-driver + sqlite-jdbc (org.xerial) | 2.4.1 / 3.53.4.0 | Apache-2.0 (SQLite itself is public domain) | SQLite storage on Windows, unit tests |
| androidx.sqlite (pulled in by android-driver) | — | Apache-2.0 | SQLite access on Android |
| Compose Multiplatform (org.jetbrains.compose runtime, foundation, ui, material3) | 1.13.0 | Apache-2.0 | Shared UI in core-ui |
| Compose Desktop (org.jetbrains.compose.desktop:desktop-jvm-windows-x64) + Skiko | 1.13.0 | Apache-2.0 | Windows app UI and rendering (app-windows) |
| kotlinx-coroutines-swing | 1.11.0 | Apache-2.0 | Main (Swing) dispatcher for the Windows app |
| Apache PDFBox (pdfbox, pdfbox-io, fontbox) | 3.0.8 | Apache-2.0 | Windows: PDF page sizes, rendering, PDF export (see docs/pdf-library-spike.md) |
| PDFBox for Android (com.tom-roush:pdfbox-android) | 2.0.27.0 | Apache-2.0 | Android: PDF text search and outline (a port of PDFBox 2; rendering stays with the platform PdfRenderer) |
| Apache Commons Logging (pulled in by PDFBox) | 1.4.0 | Apache-2.0 | Logging facade used by PDFBox |
| JNA, JNA Platform (net.java.dev.jna) | 5.19.1 | Apache-2.0 (dual-licensed Apache-2.0 / LGPL-2.1; used under Apache-2.0) | Win32 pointer API and Wintab calls (app-windows) |

## Android icons (Material Symbols)

The Android app draws most icons with **Material Symbols Rounded** by Google, Apache License 2.0
(https://github.com/google/material-design-icons). Only the icons used are copied: the original SVG files and the licence are in
`third_party/material-symbols/`, their path data unchanged in `core-ui/.../design/MaterialIcons.kt`. The app names them under
Settings > About. Windows uses the Tabler icons below.

## Bundled icons (Tabler Icons)

The app's icons (`DsIcon`, `core-ui/.../design/Icons.kt`) are the outline set of **Tabler Icons** v3.57.0 by Pawel Kuna, MIT licence
(https://tabler.io/icons). Only the icons the app uses are copied, as the original SVG files in `third_party/tabler-icons/svg/` and as path data
in `Icons.kt` (drawn at a 1.75 stroke instead of Tabler's 2). The licence text is in `third_party/tabler-icons/LICENSE`, repeated here, and is shown
in the app under Settings > About.

```
MIT License

Copyright (c) 2020-2026 Paweł Kuna

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Bundled font

| Font | Licence | Used for |
| --- | --- | --- |
| Patrick Hand, Caveat, Architects Daughter, Indie Flower, Handlee, Comic Neue, Dancing Script, Sacramento, Nunito (fixed at weight 500), Lora, Courier Prime. From the Google Fonts repository. | SIL Open Font License 1.1; each full text is shipped: `core-ui/src/commonMain/resources/fonts/<name>-OFL.txt` | Converted handwriting |
| Kalam Light, Regular, Bold. Copyright (c) 2014, Indian Type Foundry (info@indiantypefoundry.com). From the Google Fonts repository, unmodified. | SIL Open Font License 1.1; full text shipped with the app: `core-ui/src/commonMain/resources/fonts/Kalam-OFL.txt` | Converted handwriting |

## Handwriting recognition on Android (ML Kit)

ML Kit is under Google's terms (https://developers.google.com/ml-kit/terms), not an open-source
licence. It reads ink on the device, downloads language models from Google and sends usage metrics.

| Dependency | Version | Licence |
| --- | --- | --- |
| com.google.mlkit:digital-ink-recognition / digital-ink-recognition-common / common | 19.0.0 / 16.0.0 / 18.11.0 | ML Kit Terms |
| com.google.mlkit:text-recognition / text-recognition-bundled-common / vision-common / vision-interfaces (words in photos and scans; the model is in the app) | 16.0.1 / 17.0.0 / 17.3.0 / 16.3.0 | ML Kit Terms |
| com.google.android.gms:play-services-base / basement / tasks | 18.5.0 / 18.4.0 / 18.2.0 | Android Software Development Kit License |
| com.google.android.datatransport:transport-api / backend-cct / runtime | 2.2.1 / 2.3.3 / 2.2.6 | Apache-2.0 |
| com.google.firebase:firebase-annotations / components / encoders / encoders-json | 16.0.0 / 16.1.0 / 16.1.0 / 17.1.0 | Apache-2.0 |
| com.squareup.okhttp3:okhttp, com.squareup.okio:okio | 3.12.1, 2.0.0 | Apache-2.0 |
| androidx.appcompat, room, work-runtime | 1.6.1, 2.2.5, 2.7.0 | Apache-2.0 |
| com.google.guava:listenablefuture | 1.0 | Apache-2.0 |

Windows uses the recogniser built into Windows; nothing extra is shipped.

Build tools (not shipped in the app): Android Gradle Plugin 9.5.3 (Apache-2.0), Gradle 9.9.3 (Apache-2.0), SQLDelight Gradle plugin 2.4.1 (Apache-2.0), kotlinx-coroutines-test (Apache-2.0, tests only).

The phase 4 spike also tried compose-stylus (com.mohamedrejeb.stylus:stylus-jvm 0.1.12, Apache-2.0).
It is no longer a dependency: phase 5 dropped it (docs/phase4-windows-spike.md).

The Windows installer bundles a Java runtime made with jlink from Microsoft's OpenJDK 25 build
(GPL-2.0 with the Classpath Exception, which allows shipping it with an application under any
licence). The installer itself is built with jpackage and the WiX Toolset (MS-RL; a build tool,
not shipped).

## The app's own handwriting reader

`core-ui/src/commonMain/resources/ink/reader.bin` was trained for this app (scripts/beautify-reader) on open collections of pen strokes. The
collections are not shipped. Their licence asks for this credit, which also belongs on the app's About page:

| Data | Licence |
| --- | --- |
| UJI Pen Characters v2: F. Prat, M. J. Castro, D. Llorens, A. Marzal, J. M. Vilar | CC BY 4.0 |
| Pen-Based Recognition of Handwritten Digits: E. Alpaydin, F. Alimoglu | CC BY 4.0 |
| PluColl, the UNIPEN/NICI/HP collection of 1994: L. Schomaker, doi:10.5281/zenodo.7894283; as prepared by forbesjon2/penstroke | CC BY 4.0 |
| UNIPEN Train-R01/V07, only for the Strong reader (`strong.bin`): I. Guyon, L. Schomaker, R. Plamondon, M. Liberman, S. Janet and the UNIPEN donors; International Unipen Foundation, Zenodo | CC BY 4.0 according to its Zenodo page; its readme of 1999 says research only. The owner says the foundation gave permission (reported 24 December 2026); keep their reply |
| Word list `ink/words.txt`: made from SymSpell's frequency_dictionary_en_82_765 (W. Garbe), which combines Google Books Ngram data and SCOWL | MIT; CC BY 3.0; SCOWL's free licence |
| Word pairs `ink/pairs.txt`: made from SymSpell's frequency_bigramdictionary_en_243_342 (W. Garbe), from Google Books Ngram data | MIT; CC BY 3.0 |

## Microsoft WebView2 loader (Windows)

`app-windows/src/main/resources/webview2/WebView2Loader.dll`, from the NuGet package Microsoft.Web.WebView2 1.0.4402.50, unchanged. Copyright (C) Microsoft
Corporation. BSD 3-clause; the full text ships beside it (`webview2/LICENSE.txt`). The WebView2 runtime itself is part of Windows and is not shipped.

## 3D atlas

`core-ui/src/commonMain/resources/atlas/`. The credit also stands in the app (3D atlas, the i button), as the licences ask.

| Part | Source | Licence |
| --- | --- | --- |
| `models/body.atm` and what is taken from it | BodyParts3D, © The Database Center for Life Science licensed under CC Attribution 4.0 International. https://dbarchive.biosciencedbc.jp/en/bodyparts3d/ | CC BY 4.0 |
| The other `models/*.atm`, and the lung lobes in the body | Human Reference Atlas 3D Reference Object Library, HuBMAP Consortium; from the Visible Human data of the US National Library of Medicine; brain by the Allen Institute for Brain Science. https://hubmapconsortium.github.io/ccf/pages/ccf-3d-reference-library.html | CC BY 4.0 |
| `lib/three.*.js` | three.js 0.188.0, © three.js authors | MIT (`lib/LICENSE`) |

Changes to the models: fewer triangles, some parts left out, names and colours of our own, another file format (`scripts/atlas/`). The cells, molecules, crystals, atoms, planets, fields and solids, and all texts, were made for Anotelly.
