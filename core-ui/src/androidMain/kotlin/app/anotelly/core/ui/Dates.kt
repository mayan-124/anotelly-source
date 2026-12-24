package app.anotelly.core.ui

import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private var chosen: Locale? = null
private val dates: Locale get() = chosen ?: Locale.getDefault()

/** Without a region the device's own form of the language is used when it is the same one. */
actual fun datesIn(tag: String) { chosen = Locale.forLanguageTag(tag).takeIf { it.language != Locale.getDefault().language } }
actual fun deviceLanguage(): String = Locale.getDefault().language

actual fun formatDate(epochMs: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = epochMs }
    val now = Calendar.getInstance()
    val sameDay = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
        then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
    val format = if (sameDay) DateFormat.getTimeInstance(DateFormat.SHORT, dates) else DateFormat.getDateInstance(DateFormat.MEDIUM, dates)
    return format.format(Date(epochMs))
}

actual fun formatDateTime(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, dates).format(Date(epochMs))

actual fun startOfLocalDay(epochMs: Long): Long = Calendar.getInstance().apply {
    timeInMillis = epochMs
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

actual fun localDay(epochMs: Long): Long =
    java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()

actual fun weekdayLetter(day: Long): String =
    java.time.LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, dates)

actual fun formatDay(day: Long): String {
    val d = java.time.LocalDate.ofEpochDay(day)
    val pattern = if (d.year == java.time.LocalDate.now().year) "EEE, d MMM" else "EEE, d MMM yyyy"
    return d.format(java.time.format.DateTimeFormatter.ofPattern(pattern, dates))
}

actual fun isoDay(day: Long): String = java.time.LocalDate.ofEpochDay(day).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

actual fun isoStamp(epochMs: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.ROOT).format(java.time.Instant.ofEpochMilli(epochMs).atOffset(java.time.ZoneOffset.UTC))
