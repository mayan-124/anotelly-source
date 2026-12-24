package app.anotelly.core.storage

/** What reading everything once found. [database]: the database's own words, "ok" when it is sound. */
class LibraryCheck(val books: Int, val pages: Int, val strokes: Long, val database: String, val damaged: List<Damaged>) {
    /** [lostSteps]: old steps of the history that cannot be read; [pages]: pages whose saved form is damaged (rebuilt from the history when the notebook opens). */
    class Damaged(val id: String, val title: String, val pages: Int, val lostSteps: Int, val unreadable: Boolean)
    val sound get() = database == "ok" && damaged.isEmpty()
}

/** What a restore would find in a backup. [missing]: notebooks of the library that are not in it; [older]: changed here since. */
class BackupTest(val books: Int, val missing: List<String>, val older: List<String>, val bytes: Long)

/** Reads every notebook, also those in the trash, page by page, and asks the database to check itself. Changes nothing. Locked notebooks are sealed and left out. */
fun NoteStore.checkLibrary(progress: (done: Int, all: Int) -> Unit = { _, _ -> }, stop: () -> Boolean = { false }): LibraryCheck? {
    val sealed = sealedIds(); val all = (notebooks() + trashed()).distinctBy { it.id }.filter { it.id !in sealed }; var pages = 0; var strokes = 0L; val bad = ArrayList<LibraryCheck.Damaged>()
    for ((i, n) in all.withIndex()) {
        if (stop()) return null
        progress(i, all.size)
        val l = runCatching { load(n.id) }.getOrElse { bad += LibraryCheck.Damaged(n.id, n.title, n.pageCount, 0, true); null } ?: continue
        pages += l.state.pages.size; strokes += l.state.strokeCount
        if (!l.report.clean) bad += LibraryCheck.Damaged(n.id, n.title, if (l.report.manifestDamaged) l.state.pages.size else l.report.damagedPages.size, l.report.skippedOps, false)
    }
    return LibraryCheck(all.size, pages, strokes, databaseCheck(), bad)
}
