# Beautify while writing, with our own readers

Goal (the user, 23 December 2026): write a word, go on to the next, and the word before it turns into the chosen font by itself. Very high accuracy, also on bad handwriting, and it gets used to the user. This is the app's main feature.

## How it works
- `LiveBeautify` hears of finished strokes only (`EditorState.addStroke`). The word before the newest one is read and set in the font; the last word changes after a rest. No protected pen file is touched.
- `InkReader` (core-ink): a network on pen strokes (`InkNet`, plain Kotlin, 3.4 MB each), a dictionary and word pairs (`WordPrices`), a second search that cares less for the dictionary, and the device's engine as a second opinion. A judge weighs twelve things (ink, word, engine, the whole line, the words before and after, new words). `sure` decides; an unsure word stays ink. Lasso Beautify and export use it too. English only; other languages use the device's engine.
- **Two readers to choose from** (Settings, Handwriting; the Beautify button, Options): Strong (default) and Standard. They are listed in `resources/ink/models.txt`; each has a network and its own weights. To add, exchange or remove one, change that file and the files it names. No code.
- **It gets used to the user** (`HandMemory`, `LetterMemory`, `HandState`): words the reader is very sure of (0.95) and every correction are kept as shapes, at most 320, on this device only. When a letter is read, the twelve most alike of the user's own letters have a say. Undo or "ink back" takes a word out again. "Teach it my handwriting" asks for 19 words. "Forget" deletes all. It works with both readers and with any later one.
- Switch: top bar button or F7. Off by default. Careful (0.93), Normal (0.8), Eager (0.5). 14 fonts, last words with other readings.

- **Words left as ink** (25 December 2026, the user: "many times it does not work"): when the reader is not sure enough, the word is listed in the Beautify panel with its readings; a tap changes it and teaches the hand. Still shallow: the last six only, and only those read since the notebook was opened.

- **Mouse and finger writing** (25 December 2026): ink whose pressure never changes is smoothed before it is read (the stored ink is untouched). Measured on one sentence with made-up shakiness, not on real mouse writing: heavy shake, 0 of 16 words changed before, 16 after (15 right); with other shakiness 7 of 8 right and 6 sure enough to change.

- **Lines written close together** (25 December 2026, the user: "many words do not convert"): words from two lines were read as one and left as ink. A stroke's place in a line is now judged by where most of its ink lies (loops and tails do not count) and by the order of writing. Measured on real handwriting set as pages, lines split exactly right went from 33 to 80 in 100 pages at 2.6 letter heights per line, and from 13 to about 40 at 1.8. Still shallow: very tight lines (under 2 letter heights) are often mixed, and words added later between close lines can join the wrong one.
- **The device's engine** is offered in the Beautify panel when its model has not been downloaded (Android): without it names and new words are read much worse (77.7 against 89.2 in 100 in the exam below).

## Data and licences
- Standard: trained and tuned only on UJI Pen Characters v2, PluColl and Pendigits (CC BY 4.0).
- Strong: also trained on UNIPEN (442 writers). Its Zenodo page says CC BY 4.0, the readme inside (1999) says research only. The user decided on 23 December 2026 to ship both and let people choose. **Before the app is published, ask the UNIPEN foundation.** To take it out: delete its line in `models.txt`, `strong.bin` and `strong.txt`.
- ICROW-2003 allows no use for improving a reader. It was used as an exam three times, and its first result made us work on names. It was not used again since, and must not be.

## Measured on 23 December 2026 (words right, capitals ignored; with the Windows engine)
Exam on people and words no reader was tuned on, taken once:
| Set | Strong | Standard |
| --- | --- | --- |
| New kinds of words (freshx: chat, modern, names, science, capitals, sentences) | 90.7 | 88.8 |
| UNIPEN sources never trained on (unix) | 91.6 | 84.3 |
| The same with the words taken out of the dictionary | 89.2 | 81.9 |
| Real words, PluColl | not valid, see below | 86.6 |
| The same, words not in the dictionary | not valid | 80.6 |

What changes at Normal / of those right: Strong 86 to 87 % / 97 to 98 %; Standard 57 to 86 % / 95 to 99 %. Without a device engine Strong reads 84.3 / 82.5 / 77.7.

Getting used to one person, five writers never seen, after their first 50 words (half of the mistakes corrected): Standard 81.1 to 84.9, Strong 87.7 to 89.4, Strong without an engine 80.3 to 82.3. In practice and exam no writer got worse in total.

**Mistake found:** three or more of the "unseen" PluColl writers are also in UNIPEN (`leak.py`). Every PluColl number of a network trained with UNIPEN is therefore too good and is not used, also those written down earlier the same day.

Tried and left out: straightening to the writer's slant (no gain), changing the network's last layer for one person (no gain), averaging two networks (worse), asking both networks for every word (no better than Strong alone, half as slow again), reading a line cut in two ways (worse).

Speed: about 85 ms a word on this PC with several tests running at once; 66 ms was measured before, idle.

## What is still shallow
- A tablet or a real pen has not been tried; speed there is unknown.
- English only. Handwriting search still uses the old reader.
- Capitals are the most common small mistake. Chat words and abbreviations are read worst (78 % in the exam).
- The memory does not know about pens or writing speed, and it is not synced to other devices.
- Without a device engine unknown words are much weaker (78 %).
- The self-test step passed with the first version (233 of 233, 15:10). It has **not** been run with the two readers and the memory: Windows stopped taking simulated input that evening.

## Doing it again
Scripts: `scripts/beautify-reader/` (copies; they run in `%LOCALAPPDATA%\AnotellyEvaluation`, folders `train` and `bench`). `run.sh` runs the app's reader on sets, `rate.py` and `late.py` score, `fit.py` learns the weights, `mknew.py` and `mkhandu.py` make the sets, `export.py` writes a network. `run.sh` needs `build/testcp.arg`: `gradlew -I scripts/beautify-reader/cp.init.gradle :app-windows:printTestCp`.
