# Light, quiet, fast

Asked for by the user on 24 December 2026: use very little memory, run quietly on both platforms, use few resources, work very fast.

## How it is measured
- Without a window: `WholeAppTest` draws the whole Windows app into memory and prints lines starting with `PERF` (frames, memory, start).
- With the window: `scripts/measure-windows.ps1` (about 25 s per run, fresh data, never moves the mouse): time to the window, memory, processor use at rest.

## Figures in the real window (24 December 2026, this PC, empty library)
| | Old Java options | New, packaged | New, with the start cache |
|---|---|---|---|
| Window on screen after | 2.0 s (not packaged) | 3.9 s (first start after building) | 1.1 s |
| Processor work until settled | 5.9 s | 5.2 s | 3.3 s |
| Memory in use | 293 MB | 290 MB | 293 MB |
| Memory reserved | 392 MB | 350 MB | 348 MB |
| Processor at rest | 0.2 % of one processor | 0.2 % | 0.4 % |

**The memory in use did not go down in the real window**, although it does without one (about 260 to 180 MB with a full notebook). Java takes about 150 MB, of which the notebooks' heap is 26 MB. The rest appears only with a window.

Where it goes (second round, one run each, with the start cache):
| Drawing | In use | Reserved | At rest |
|---|---|---|---|
| Graphics card, Direct3D (as before) | 291 MB | 339 MB | 0.4 % |
| Smaller graphics cache and two buffers | 293 MB | 345 MB | 1.0 % |
| Graphics card, OpenGL | 286 MB | 326 MB | 0.4 % |
| **Without the graphics card** | **202 MB** | **200 MB** | 0.8 % |

So about 90 MB belong to the graphics card's driver, whichever way it is used; the cache and buffer options change nothing and were not taken. Minimised, the figures stayed the same in this round.

## Figures without a window (the whole app drawn into memory)
| | Before | Now |
|---|---|---|
| Whole process, full notebook open | about 260 MB | about 180 MB |
| What the app itself keeps | 13 to 18 MB | the same |
| First library drawn | 2.0 to 2.9 s | 0.9 s with the start cache |
| Frames while nothing happens | none | none |
| Scrolling / writing on a full page, median | 7 / 6 ms | the same |
| Installed app's folder | 168 MB | 158 MB (the start cache adds about 80 MB on the PC) |

The self-test in the real app (24 December 2026, with these Java options and the clean look): all 255 checks passed; pen to ink on screen, median 3.3 ms, 95 % within 7.2 ms.

## Figures on the tablet (24 December 2026: realme Pad, Android 11, 60 Hz; small release version, separate test app)
| | |
|---|---|
| Cold start (Android's own figure) | 0.2 s; 0.65 s the very first time |
| Coming back from the home screen | 0.06 s |
| Memory: library / sample notebook / after writing with Beautify | 49 / 84 to 93 / 122 MB |
| Memory with the 3D atlas open | 196 MB; 172 MB just after closing it, because the system's web engine stays loaded |
| Memory in the background | 44 MB; 149 MB after the atlas had been used |
| Processor at rest / in the background | 0.0 % / 0.5 % of one processor, over 10 s; no services running |
| Screen refreshes skipped while scrolling | 0 to 2.4 % (5 runs), dotted page with text and ink, and a nearly empty notebook |

Android's own "janky frames" says 50 % there. It counts every frame that takes over 16.7 ms from start to finish, also when it still reaches the screen in time; the skipped refreshes are what the eye sees. One frame takes 15 to 18 ms, about 11 of them graphics.

Found and fixed on the way:
- **The small release version ended at once when started**: the shrinker had removed a constructor that is only reached by name (WorkManager's database). A rule keeps it now.
- More opened at the top although its button is at the foot; the tour's third tip was cut off by the screen's edge.
- Dotted paper is one repeated picture instead of some 1,500 dots per page. **It made no measurable difference** to scrolling; kept because it is less work and looks the same.

## What was done
1. **Java's memory** (`app-windows/jvm.options`, used by the installer and the scripts): the simple collector, smaller object headers, a small start, at most 1.5 GB, unused memory given back.
2. **Start cache** (`StartCache.kt`): Java keeps the app's classes ready in a file. Every PC makes its own once per version, 90 s after a start, on mains power, at the lowest priority, without a window and only with a made-up notebook. If it cannot be made, the app starts as before.
3. **At rest**: three seconds after minimising, or two minutes behind other windows, page pictures, drawn PDF pages and the handwriting reader are given back. They come back by themselves. Android does the same when the system says the app is in the background.
   Minimised, the app also hands its memory back to Windows (added after the measurements above; in a test process 97 MB became 7 MB).
4. **Advanced choice** (Settings, Appearance, "Use less memory"): drawing without the graphics card. Off by default, because large screens may feel slower.
5. **No looking around**: the check for files opened from Explorer ran every 0.4 s; now the system wakes the app only when one arrives.
6. **Smaller installer**: database files for other systems are left out.
7. **Limits in tests**: a full notebook and the library after closing it have a memory limit, and both must come to rest.

## What is still shallow
- **With the graphics card, memory in the real window is still about 290 MB**, as before this round.
- "Use less memory" was measured through the same Java option, not through the setting itself, and never on a large screen. Handing memory back while minimised was not measured in the real window.
- One run for each setup, with an empty library: small differences mean nothing yet.
- The tablet was measured once, for some 20 minutes, with small notebooks. No large notebook, PDF, recording, sync, reminder or real stylus was tried in the small version, and nothing over a longer time.
- After the web panel or the 3D atlas, Android keeps the system's web engine loaded (about 100 MB) until the app ends.
- The start cache was tried in the packaged folder, not after a real installation. In a folder the user cannot write to it is not made.
- Two launchers lie in the program folder; `AnotellyPrepare.exe` is only for the start cache.
- The web panel and the 3D atlas run in the system's browser (WebView2), which takes its own memory while open; not measured.
- Battery use was not measured.
