# Audio notes

Written 23 December 2026, before the code.

## What the best apps offer
Notability: sound linked to ink, replay of the page as it was written, speed, skip, gain, transcripts. Goodnotes and OneNote: recordings with playback.

## What we build
- Record while writing, with pause. The level shows live. Leaving the notebook stops and saves. A minute at most is lost if the app dies.
- Every stroke already stores when it was written, so all ink links to the sound, on every page, with nothing to switch on.
- Play: the page follows, what was being written is marked, and ink written later is faded. Select ink and choose Play from here.
- A list of recordings: rename, delete with undo, jump, add a named mark while recording or playing.
- Speed 0.5 to 3 times without changing the voice's pitch, skip 10 seconds, skip silence, a louder setting, a sound picture to scrub on.
- One format on both platforms (16 kHz mono, about 29 MB an hour), so a class recorded on the tablet plays on the PC.
- Export as a WAV file any player opens.

## How it is stored
Recordings are pieces of 30 seconds, stored as notebook files, so backup, notebook files, copying and sync carry them. They are read only
when played, never when the notebook opens. The list of recordings is notebook information that older apps skip.

## Left for later
Turning speech into text (it needs a speech model), stereo, recording with the screen off for hours (Android limits it).

## What is still shallow

Written after building, 23 December 2026, and checked then by automated tests and pictures of the screens.
On 24 December 2026 recording, background recording, playback and ink that comes with the sound were tried on a tablet; the bar with Pause and Stop had never come up there and now does. Not tried: a call, unplugging, the screen off.

- The microphone and playback were tested with made-up devices only, never with a real recording.
- Sound is stored with a simple four-to-one compression: about 29 MB an hour. No cleaning of noise, no text from speech.
- 24 December 2026: when a call or another app takes the microphone, or it is unplugged, what was heard is saved at once, the bar says so,
  and recording goes on by itself when the microphone is back. That stretch is left out, not kept as silence. Stop always works. A call or
  pulled-out headphones pause a recording that is being played (Android only). Tested with made-up devices only; a real call was never tried,
  Android 8 and 9 do not tell an app that it hears silence, and on Windows a microphone that is silenced by another app is not noticed.
- On Android recording goes on with the screen off through a foreground service, also not tried.
