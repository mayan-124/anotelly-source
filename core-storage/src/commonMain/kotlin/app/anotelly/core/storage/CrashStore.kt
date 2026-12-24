package app.anotelly.core.storage

/** Where the last crash report lies: outside the database, which may be the part that broke. */
interface CrashStore { fun read(): String?; fun write(text: String); fun clear() }
