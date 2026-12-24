# Auto-Beautify

Manual review remains the default. Inspired by the in-place handwriting features of note apps, this opt-in mode would convert one completed word at a time. Avoid any editor or input subscription until all prerequisites hold. Unavailable modes must say why in Settings > Handwriting and cannot be activated through saved preferences, shortcuts or a shelf.

## Preconditions

- Windows PenEvent.inContact in app-windows/src/main/kotlin/app/anotelly/windows/input/PenInput.kt describes one event. PenInputService.penRecentlyActive in the same directory describes recent activity. Android LiveEngineLayer.isDrawing in app-android/src/main/java/app/anotelly/android/ink/LiveEngineLayer.kt is local to one live renderer. None proves current contact across the editor at commit time. Never poll a timer as a substitute. No protected edits.
- A held-out per-engine and per-mode validation is required. Careful, Normal and Eager require calibrated evidence including coverage, non-text false conversions and an upper 95% error bound below 1%. Reject unsupported engines, zero trials and any negative case converted. Ranked alternatives alone provide no calibration.
- Until both requirements are met, leave production disabled. Test the decision process offline using synthetic inputs and an injected clock. Do not attach a drawing observer.

## Behavior and verification

Use completed document strokes, grouped with the existing segmenter, excluding non-writing tools. Default pause 1000 ms, adjustable. A new stroke invalidates pending recognition even if the next pen-up returns to the same coordinates. Restart after the latest pen-up. Account for delayed dots and crosses. Only accept a single word classified as text, with no uncertain symbols, diagrams or formulae. Run recognition off the drawing path. Serialize state checks and the edit. Compare notebook, page, revision, source stroke IDs, contact epoch, preference and elapsed time. Cancel in-flight work on changes or shutdown. Keep uncertain results as ink.

Use manual Beautify's linked inktext and its one-step Undo, Redo, alternatives, retype and Show original ink. Suppress restored IDs until new user ink. Test invalidation at the final write and during suspended recognition, no callback when blocked, a single callback for one eligible word and no automatic reapplication. Compare p95 frame times on matched hardware before any future activation. A disabled feature has no active frame-time measurement.

## Live sequence and independent delivery steps

1. Simulate on immutable page coordinates. On a new start beyond the previous word with a clear horizontal gap or clear new line and plausible elapsed time, queue that word alone immediately. Nearby marks invalidate it and restart the 1000 ms last-word delay on lift. Separate asynchronous reading from commit. Discard late completions after cancellation, undo, restore, navigation, source changes or disable. Test two through four words with a manual clock and suspended reader.
2. Require synchronous, complete event coverage. Treat unknown state, current contact or events within 700 ms as busy, even when the configurable 300 ms settle time has expired. Recheck source, live state, eligibility and both delays inside one serialized edit. Any platform lacking coverage stays disabled. Use public writers to qualify at most the most conservative passing mode per engine and language. Require personal review before unlocking others.
3. After both gates, fit linked text inside its source rectangle at original height, reducing width by a small font reduction or declining if it cannot fit. Preserve adjacent ink. One edit per word, Undo/Redo, suppress restored IDs after Undo or Show original ink, tap for alternatives and editing. Verify save/reopen on dummy books. Offer accessible Handwriting mode and delay controls, Desk toggle, indicator, tooltip and Windows shortcut. Evaluate a notebook override separately. Benchmark paired identical drawing workloads on both devices and report run counts and p95 before release.

## Isolated fit experiment

Use the font's actual outline bounds, including existing asset padding. Preserve the box height, center horizontally and allow up to 10% horizontal compression. Decline further shrinkage, empty or unsupported shapes, highlighters, keep-ink decisions and invalid geometry. Verify every edge after shaping. Exercise the existing linked edit in generated notebooks, including an adjacent word, alternatives, Undo/Redo, Show original ink and reload. This helper cannot authorize or trigger an automatic edit. Retain the disabled explanation for each mode until validation.

## What is still shallow

The offline WordQueue simulator has no production caller. Its owner must supply complete grouped words, contact snapshots, unchanged-source and eligibility checks and a serialized commit. No reliable complete contact stream, calibrated classifier, fitted automatic edit, undo/redo integration, saved controls, indicator, override, shortcut or device performance result. The unavailable-state UI remains in place.
