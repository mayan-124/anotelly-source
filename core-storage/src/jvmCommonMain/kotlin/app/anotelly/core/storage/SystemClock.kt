package app.anotelly.core.storage

/** Wall-clock milliseconds, for [NoteStore] and [NotebookSession]. */
val systemClock: () -> Long = { System.currentTimeMillis() }
