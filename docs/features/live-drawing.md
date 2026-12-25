# Live drawing mode (Auto / Compatibility)

Settings → Brush quality → **Live drawing**.

- **Auto** (default): on a tablet (short side 600 dp or more) with Android 10 or later the ink pens and stamp brushes draw through the front-buffered engine layer (lowest latency). Phones and older Android draw through Jetpack Ink, exactly as Compatibility does.
- **Compatibility**: never creates the engine layer. Strokes draw through Jetpack Ink. Use this when the engine layer misbehaves on a device (late or missing strokes, flicker).

## Why phones do not use the engine layer
On one friend's phone, opening the Beautify panel covered the lower part of the screen with coloured static for about 0.6 s. Compatibility stopped it (reported 2026-12-25; the phone's model is not known). The static is the phone showing graphics memory that was never drawn into, with the engine layer's always-on-top surface under a popup. It could not be reproduced here, so the fix is the tested way out: Auto does not create that surface on phones.

**Still shallow:** a phone has no way to ask for the engine layer, and a tablet with the same fault needs Compatibility chosen by hand.

It takes effect the next time a notebook is opened. It is saved (`brush.liveDrawing`). Only the Android canvas reads it; Windows has no front-buffer layer, so it does nothing there.

Does not touch pen input, pressure, smoothing or palm rejection.

## Measuring
Settings → "Show frame time" shows, besides the old numbers: the UI frame gap, the wait between a pen sample being made and read ("input wait"), the number of strokes, how many are still on the live layer, and Java and native memory. The same line is logged every 2 s as `AnotellyPerf` in logcat.

Debug builds also have a stress harness (`adb shell am broadcast -a app.anotelly.android.STRESS --ei strokes 400 --ez cache false`) that draws synthetic stylus strokes through the real input path.
