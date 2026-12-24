# Finger-tap undo and redo

## What the best apps offer
- Procreate: a two-finger tap undoes, a three-finger tap redoes; holding two fingers repeats undo.
- Goodnotes: a two-finger tap undoes (a setting), with palm and stylus rules so a resting hand is ignored.
- Notability and others: toolbar buttons only.

## What we build
- **Two-finger tap = undo, three-finger tap = redo**, Android only (on Windows touch is reported as a
  mouse, so separate fingers cannot be seen; the keyboard shortcuts cover it and Settings says so).
- Settings → Undo and redo: "Two-finger tap undoes" and "Three-finger tap redoes", each on by default and
  each can be turned off; "Tap speed" (Fast 200 ms, Normal 300 ms, Relaxed 450 ms) as the advanced option.
- After a tap a one-line hint says what happened: "Undid: Stroke", "Redid: Erase", "Nothing to undo".

**It never clashes with writing, panning or palm rejection.** The recogniser (`FingerTapDetector`, shared
code, unit-tested) only watches touches before the page sees them; it consumes nothing, so the pen
controller, the touch router and the page tools behave exactly as before. A tap needs:
- 2 or 3 fingers and nothing else: any stylus, eraser end or mouse contact, a stylus seen in the last
  600 ms (touching or hovering), or a fourth finger cancels it;
- all fingers land within 200 ms of each other and lift within 200 ms of each other, and no finger lands
  again after one lifted;
- the whole touch lasts at most the tap speed;
- no finger moves more than 10 dp, so pans and pinches (and the router's own restore of tiny pan jitters)
  never count.

**Finger drawing and finger erasing.** With "Finger draws" on, the second finger already turns a stroke
into a pan, so a two-finger tap leaves no ink. With the Eraser tool and fingers drawing, the first finger
may erase on touch: the tap then takes that erase back together with the step it meant to undo (steps made
while the fingers were down belong to the tap).

**Lasso.** A second finger cancels a selection drag already (page tool layer), so a tap during a drag only
drops the drag.

## Left for later and why
- Press and hold two fingers for repeated undo: needs a long-press timer that must not fight the pan/zoom
  recognition, and it was not asked for.
- Three-finger swipes (cut, copy, paste) and other gestures.
- Windows touch-screen taps: would need raw touch messages, which live in the pen input code that this
  batch must not touch.

## What is still shallow
See `docs/progress-depth-history.md`.
