package app.anotelly.core.storage

private fun Throwable.chain(): Sequence<Throwable> = generateSequence(this) { it.cause }.take(12)
private val DISK_NAMES = listOf("SQL", "IOException", "NoSpace")
/** What the database says when the statement itself is wrong; the next try would end the same way. */
private val OURS = listOf("constraint", "syntax", "no such table", "no such column", "datatype mismatch")

/** The disk or the database file refused (full, busy, read error): worth trying again. Anything else is a mistake of the program. */
fun Throwable.isStorageTrouble(): Boolean = chain().any { e -> val n = e::class.simpleName.orEmpty(); val m = e.message.orEmpty().lowercase(); DISK_NAMES.any { it in n } && OURS.none { it in m } }

/** No room is left on the disk. */
fun Throwable.isDiskFull(): Boolean = chain().any { e -> val m = e.message.orEmpty().lowercase(); "disk is full" in m || "sqlite_full" in m || "no space" in m || "enospc" in m || "not enough space" in m || "Full" in e::class.simpleName.orEmpty() }
