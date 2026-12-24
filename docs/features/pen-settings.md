# Per-pen settings

## What the best apps offer

- **Goodnotes / Notability:** each pen in the toolbar remembers its own colour, thickness and type;
  a pressure-sensitivity slider and a short stroke preview; colour row with custom colours.
- **Freenotes and similar tablet note apps:** a per-pen panel with stability (smoothing),
  tip size, pressure sensitivity, thickness with plus and minus, concentration (opacity) and a
  handwriting-prediction switch, plus a reset.
- **Procreate / Krita:** a live preview stroke, stabilisation strength, tapered ends (tip size),
  an editable pressure curve, tilt response, and per-brush settings that are saved and reset
  separately.

## What we build

**Opened from the pen button.** Tapping the pen type that is already selected (or the gear
button next to the pen types) opens the panel for that pen. The highlighter has the same
panel from its own gear button. Windows: `Ctrl+Shift+P` opens it; `[` and `]` make the current
pen thinner and thicker.

**Main page (simple by default):**
- Live preview stroke at the top: an S-curve drawn with rising and falling pressure, some
  tilt and a little hand jitter, drawn with the shared stroke renderer and the current
  settings, so every change shows at once.
- **Stability** 0–100 %: how much a finished stroke is smoothed.
- **Tip** 10–100 %: width of the stroke's ends. 100 % gives blunt ends; lower values taper the
  start and end to a point.
- **Sensitivity** 0–150 %: how much pressure changes the width (0 = constant width).
- **Thickness**: width in points with − and + buttons and a slider (0.3 to 40 points).
- **Concentration** 5–100 %: opacity.
- **Handwriting prediction**: draws a short predicted tail ahead of the pen to hide latency.
  Never stored.
- **Colour row**: the pen's own colours; tap to use, `+` adds the current colour or opens the
  colour picker; long-press or right-click removes a custom colour.
- **Reset**: this pen back to its defaults (one tap, the panel shows the defaults at once).

**Advanced page:**
- **Pressure curve**: softer to firmer (exponent 0.4–2.5), drawn as a graph, with Soft, Linear
  and Firm presets.
- **Tilt response** 0–100 %: how much tilting the stylus widens the line (shading).
- A sentence on what each control does.

**Behaviour.**
- Each pen type (ballpoint, pen, fountain, pencil, marker, brush, calligraphy, highlighter)
  keeps its own settings. Switching pens restores that pen's settings.
- Settings are saved in the app's settings table and restored when the app starts.
- Sensitivity, pressure curve, tilt response and tip are stored **with each stroke** (stroke
  extension tag 1, see `docs/note-format.md`), so changing a pen later does not restyle what
  was already written. Older app versions skip the extension and draw such strokes with the
  default feel.
- Stability is applied once, when a stroke is finished (shared code, both platforms).
- The device-wide pressure calibration on Windows (Settings, Input) still applies on top.
- Changing settings is not an undo step (as in every app studied); strokes drawn with them
  undo as usual.

## Left for later, and why

- **Live stabilisation while drawing** (a "lazy" pull-string pointer). It needs changes in the
  live input paths (`PenInputController`, `Smoothing.kt`), which the standing rules forbid.
  Stability is applied when the stroke is finished, so a strong setting visibly settles the
  stroke on lift.
- **A freely editable pressure-curve graph** with draggable points: the curve is one exponent.
- **Per-pen textures and custom brush shapes.**
- **Android prediction switch**: Android's live ink already predicts in `PenInputController`,
  which may not be changed; the switch is saved but has no effect there.

## Built (batch C)

- Shared: `core-ink` `PenConfig.kt` (settings, encoding, `Stabilizer`, `StrokeWidths`,
  `CurveFit`), `core-model` `StrokeFeel` (stroke extension 1), `core-ui` `PenSettingsPanel.kt`,
  `ToolState` per-pen settings, `AppSettings` saving (`pens.config.<type>`, `pens.current`).
- Windows: prediction on the live layer (`canvas/InkPrediction.kt`), `Ctrl+Shift+P`, `[`, `]`.
- Android: Ink brush families built per pen feel (`InkConversion.family(id, feel)`), so live and
  stored strokes follow sensitivity, the curve (Bézier fit), tilt response and tapered tips.
- Tests: `PenConfigTest` (core-ink), `FormatRoundTripTest` feel case (core-model),
  `PenSettingsTest` (core-ui), `InkPredictionTest` (Windows), and the Windows self-test step
  "pen settings" (keys, panel, a synthetic-pen stroke carrying the settings, prediction not
  stored). Screenshot: `docs/images/batch-c/pen-settings-panel.png`.

## What is still shallow

- **Stability is applied on lift, not while drawing.** A strong setting makes the stroke visibly
  settle when the pen lifts. Live stabilisation needs the forbidden input files.
- **Android prediction switch does nothing**: Android always predicts (in `PenInputController`,
  which may not be changed). The switch works on Windows only.
- **Android pressure curve is approximated** by a cubic Bézier. It follows the shared curve within
  6 % from 20 % pressure up; below that the softest curves differ by up to 16 %.
- **Android tapered tips** use Ink's distance-from-ends behaviour, which does not shorten the taper
  on very short strokes as the shared renderer does; very short strokes look thinner on Android.
- **Nothing ran on an Android device**; the Android part is compiled and linted only.
- **The panel's Advanced page and colour row were not clicked through by the self-test**; the
  self-test opens the panel with the keyboard and sets values through the app state. Sliders,
  −/+, Reset and colour add/remove are covered by unit tests of the state they change, not by
  real clicks.
- **No pen-button mapping**: the stylus side button still only erases (when that setting is on);
  it cannot open the panel or switch pens.
- **Settings are not undoable** (by design, as in the apps studied), and there is no per-notebook
  pen set: settings are app-wide.
- **The old opacity chips and width dots in the toolbar remain** as quick choices; they now change
  the current pen's own settings.
