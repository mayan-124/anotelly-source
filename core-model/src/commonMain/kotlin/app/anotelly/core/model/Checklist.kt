package app.anotelly.core.model

/**
 * To-do lists in a text box (docs/features/checklists.md). The box's list type is [LIST]; a finished line is stored with
 * [MARK] in front of its words, so an app that does not know the type still shows what was done.
 */
object Checklist {
    const val LIST = "check"
    const val MARK = "[x] "

    /** Whether each line of [text] is finished. */
    fun done(text: String): BooleanArray = text.split('\n').let { l -> BooleanArray(l.size) { l[it].startsWith(MARK) } }

    /** [text] without the marks. */
    fun words(text: String): String =
        if (MARK !in text) text else text.split('\n').joinToString("\n") { it.removePrefix(MARK) }

    /** [text] with line [line] ticked, or cleared when it was ticked. A line that does not exist changes nothing. */
    fun toggle(text: String, line: Int): String {
        val lines = text.split('\n')
        if (line !in lines.indices) return text
        return lines.mapIndexed { i, l -> if (i != line) l else if (l.startsWith(MARK)) l.removePrefix(MARK) else MARK + l }.joinToString("\n")
    }

    /** The line of [text] that holds offset [at]. */
    fun lineAt(text: String, at: Int): Int = text.substring(0, at.coerceIn(0, text.length)).count { it == '\n' }

    /** [text] of a to-do list as plain text for reading and export: "[ ] milk", "[x] bread". */
    fun plain(text: String): String = text.split('\n').joinToString("\n") { if (it.startsWith(MARK)) it else "[ ] $it" }

    /** Where offset [at] of the stored [text] is in [words]. */
    fun toWords(text: String, at: Int): Int {
        var stored = 0
        var shown = 0
        for (line in text.split('\n')) {
            val mark = if (line.startsWith(MARK)) MARK.length else 0
            if (at <= stored + line.length) return shown + (at - stored - mark).coerceIn(0, line.length - mark)
            stored += line.length + 1
            shown += line.length - mark + 1
        }
        return (shown - 1).coerceAtLeast(0)
    }

    /** Where offset [at] of [words] is in the stored [text]: after the mark, never inside it. */
    fun toStored(text: String, at: Int): Int {
        var stored = 0
        var shown = 0
        for (line in text.split('\n')) {
            val mark = if (line.startsWith(MARK)) MARK.length else 0
            val length = line.length - mark
            if (at <= shown + length) return stored + mark + (at - shown).coerceAtLeast(0)
            stored += line.length + 1
            shown += length + 1
        }
        return text.length
    }

    /**
     * The stored text after typing turned [before] into [after] with the caret at [caret], and the caret for it. Backspace at
     * the start of a finished line eats into its mark: the line is then cleared, and its words stay. Typing "[x]" at the
     * start of a line ticks it.
     */
    fun typed(before: String, after: String, caret: Int): Pair<String, Int> {
        val shrunk = after.length < before.length
        var at = caret
        var start = 0
        val out = after.split('\n').joinToString("\n") { line ->
            val from = start
            start += line.length + 1
            if (line.startsWith("[x]") && !line.startsWith(MARK)) {
                val fixed = if (shrunk) line.removePrefix("[x]") else MARK + line.removePrefix("[x]")
                if (at >= from + 3) at += fixed.length - line.length else if (at > from) at = from
                fixed
            } else line
        }
        return out to at.coerceIn(0, out.length)
    }
}
