# Live drawing mode (Auto / Compatibility)

Settings → Brush quality → **Live drawing**.

- **Auto** (default): on Android 10 and later the ink pens and stamp brushes draw through the front-buffered engine layer (lowest latency). Older Android falls back by itself.
- **Compatibility**: never creates the engine layer. Strokes draw through Jetpack Ink. Use this when the engine layer misbehaves on a device (late or missing strokes, flicker).

It takes effect the next time a notebook is opened. It is saved (`brush.liveDrawing`). Only the Android canvas reads it; Windows has no front-buffer layer, so it does nothing there.

Does not touch pen input, pressure, smoothing or palm rejection.

## Measuring
Settings → "Show frame time" shows, besides the old numbers: the UI frame gap, the wait between a pen sample being made and read ("input wait"), the number of strokes, how many are still on the live layer, and Java and native memory. The same line is logged every 2 s as `AnotellyPerf` in logcat.

Debug builds also have a stress harness (`adb shell am broadcast -a app.anotelly.android.STRESS --ei strokes 400 --ez cache false`) that draws synthetic stylus strokes through the real input path.
