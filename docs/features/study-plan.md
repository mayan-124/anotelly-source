# Study plan

Written 23 December 2026, before the code.

## What the best apps offer
MyStudyLife and Notion templates: exams and tasks by day. Anki: how many cards fall due. No note app joins them with the notebooks themselves.

## What we build
An exam has a name, a date, notebooks to learn, minutes for each weekday and a last-days share for revision. The plan spreads the pages over the days
(first reading, then a second look before the exam), adds the flashcards due, and keeps within the minutes. Miss a day and the rest is shared out again.
Today's tasks are on the home screen: open the notebook at the right page, tick off, skip. Progress and an honest warning when time is too short.
A reminder at a chosen time, on Android also when the app is closed. Several exams share the day by nearness. Export to a calendar file.

## Left for later
Calendar connections, time tracking for each task, sharing a plan.

## What is still shallow

Written after building, 23 December 2026. Nothing below has been tried by hand on a tablet or in the running Windows app; it was checked by automated tests and pictures of the screens.

- Reading time is one number for all pages of an exam; it does not learn from how long you really take.
- Pages of a locked notebook are not planned.
- The plan stays on its device; sync does not carry it.
- On Windows the reminder only comes while Anotelly is open. The Android reminder is set twice: within ten minutes of its time on a device in use, and once more for one that has long lain still, which Android may bring up to two hours late. The alarm was seen in Android's list on a tablet (24 December 2026), the notification was not.
