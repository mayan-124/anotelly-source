package app.anotelly.core.ui

/** Short local date (and time for today), e.g. "7 Dec 2026" or "14:05". */
expect fun formatDate(epochMs: Long): String

/** Date and time, for comparing two copies that may differ only by minutes. */
expect fun formatDateTime(epochMs: Long): String

/** Epoch ms of local midnight at the start of [epochMs]'s day. */
expect fun startOfLocalDay(epochMs: Long): Long

/** The local calendar day of [epochMs] as days since 1 January 1970, so days in a row are numbers in a row (also over a clock change). */
expect fun localDay(epochMs: Long): Long

/** The first letter of the weekday of [day] ([localDay]), in the user's language. */
expect fun weekdayLetter(day: Long): String

/** A day ([localDay]) with its weekday, e.g. "Mon, 7 Dec". */
expect fun formatDay(day: Long): String

/** A day as 20261207 and a moment as 20261207T140500Z, for calendar files. */
expect fun isoDay(day: Long): String
expect fun isoStamp(epochMs: Long): String

/** The language dates are written in, by its tag. Only dates: the system's own number format stays as it is. */
expect fun datesIn(tag: String)

/** The device's language, e.g. "hi". */
expect fun deviceLanguage(): String
