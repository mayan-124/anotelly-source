# Study flow: one daily review, streaks and keys

Spec written before the code, 23 December 2026. Code: `core-ui/.../Activity.kt`, `shell/ShellStudy.kt`, `HomeToday.kt`.

## What the best apps offer

Anki and RemNote: one daily session over every deck, "again" cards return in the same session, undo of the last answer,
Space and 1 to 4 on a keyboard, a year of activity. Duolingo and Forest: a streak that is hard to lose by accident.

## What we build

1. **Review starts at once** from the library, with the first notebook that has cards due.
2. **Next notebook:** the end of a review offers the next notebook with cards due, until none are left.
3. **Again returns:** a card answered Again comes back at the end of the session (up to three times).
4. **Undo answer:** puts the card's schedule back and shows it again.
5. **Keys:** Space or Enter shows the answer; 1, 2, 3, 4 = Again, Hard, Good, Easy; Backspace undoes the last answer.
6. **Activity:** a day counts when you changed a page, answered a card or finished a focus session. Kept on this device as
   a small count per day, never what you wrote.
7. **Your week:** seven dots, the current and best streak, totals, and twelve weeks of activity.
8. **Reset** in the same panel, with a question first.

A streak counts days in a row up to today; today without activity yet does not break it.

## Edge cases

Local days, so a time-zone change can move one day's count, never delete it. A clock set back adds to that earlier day.
The log keeps 400 days. Damaged entries are skipped. A card deleted during a review is skipped.

## Left for later, and why

- Mixing cards from several notebooks in one queue: a card is a region of a page, so its notebook has to be open.
- Reminders: needs notification permission on Android and a background task on Windows.
- Typed cards, Anki files: batch 10.

## Added 24 December 2026

- **Full window:** a review fills the window with the question and answer beside each other (below each other when it is tall). A button
  moves it to the panel and back without losing the place; the choice is remembered.
- **Tape:** from five strips on, the list can be narrowed to this page, covered, lifted or one colour, and those shown lifted or covered together.
- **Deck:** from five cards on, show all, due, new, hard (forgotten twice or more) or this page's cards, sort by page, due date or
  hardest, and practise just the ones shown.

## What is still shallow

- One notebook at a time: Next opens the next notebook, it does not mix decks.
- Taking an answer back restores the card but not the day's count of answers.
- Page changes are counted as edit steps, so one long eraser drag counts as one and ten short strokes as ten.
- The streak has no goal, freeze or reminder.
- Keys 1 to 4 and Space work on Windows. An Android tablet with a keyboard has only Tab and Enter.
- Not checked on a device or with a screen reader.
