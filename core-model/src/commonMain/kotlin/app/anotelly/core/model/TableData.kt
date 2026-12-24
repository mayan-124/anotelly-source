package app.anotelly.core.model

import app.anotelly.core.model.math.CellRef
import app.anotelly.core.model.math.MathException
import app.anotelly.core.model.math.MathParser
import app.anotelly.core.model.math.MathText
import app.anotelly.core.model.math.eval
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a table element holds, stored as JSON in the element's text (docs/features/tables-and-maths.md). [widths] and [heights] are shares: they are
 * scaled to the element's box, so a resized table keeps its proportions. Immutable; every change gives a new one.
 */
@Serializable
data class TableData(
    val cells: List<List<String>>,
    val widths: List<Float>,
    val heights: List<Float>,
    val header: Boolean = true,
    /** The first column is written like the header. */
    val side: Boolean = false,
    val banded: Boolean = true,
    /** Per column: "start", "center" or "end"; anything missing is decided by the cell (numbers to the right). */
    val aligns: List<String?> = emptyList(),
) {
    val rows: Int get() = cells.size
    val cols: Int get() = widths.size

    fun cell(r: Int, c: Int): String = cells.getOrNull(r)?.getOrNull(c).orEmpty()

    fun with(r: Int, c: Int, text: String): TableData =
        if (r !in 0 until rows || c !in 0 until cols) this else copy(cells = cells.mapIndexed { i, row -> if (i != r) row else row.mapIndexed { j, t -> if (j == c) text.take(MAX_TEXT) else t } })

    fun addRow(at: Int): TableData = if (rows >= MAX_ROWS) this else copy(cells = cells.toMutableList().also { it.add(at.coerceIn(0, rows), List(cols) { "" }) },
        heights = heights.toMutableList().also { it.add(at.coerceIn(0, rows), heights.average().toFloat()) }).shifted(at, true, 1)

    fun addCol(at: Int): TableData = if (cols >= MAX_COLS) this else at.coerceIn(0, cols).let { k ->
        copy(cells = cells.map { r -> r.toMutableList().also { it.add(k, "") } }, widths = widths.toMutableList().also { it.add(k, widths.average().toFloat()) },
            aligns = List(cols) { aligns.getOrNull(it) }.toMutableList().also { it.add(k, null) }).shifted(k, false, 1)
    }

    fun removeRow(at: Int): TableData = if (rows <= 1 || at !in 0 until rows) this else copy(cells = cells.filterIndexed { i, _ -> i != at }, heights = heights.filterIndexed { i, _ -> i != at }).shifted(at, true, -1)

    fun removeCol(at: Int): TableData = if (cols <= 1 || at !in 0 until cols) this else
        copy(cells = cells.map { r -> r.filterIndexed { i, _ -> i != at } }, widths = widths.filterIndexed { i, _ -> i != at }, aligns = List(cols) { aligns.getOrNull(it) }.filterIndexed { i, _ -> i != at }).shifted(at, false, -1)

    fun moveRow(from: Int, to: Int): TableData = if (from !in 0 until rows || to !in 0 until rows) this else copy(cells = cells.moved(from, to), heights = heights.moved(from, to))
    fun moveCol(from: Int, to: Int): TableData = if (from !in 0 until cols || to !in 0 until cols) this else
        copy(cells = cells.map { it.moved(from, to) }, widths = widths.moved(from, to), aligns = List(cols) { aligns.getOrNull(it) }.moved(from, to))

    fun align(col: Int, how: String?): TableData = copy(aligns = List(cols) { if (it == col) how else aligns.getOrNull(it) })

    /** Rows in order of column [col]: numbers by size, words by letter, empty cells last. The header row stays on top. */
    fun sorted(col: Int, descending: Boolean): TableData {
        val top = if (header) 1 else 0
        if (rows - top < 2 || col !in 0 until cols) return this
        val shown = values()
        val order = (top until rows).sortedWith { a, b ->
            val x = shown[a][col].trim(); val y = shown[b][col].trim()
            val nx = numberOf(x); val ny = numberOf(y)
            val k = when {
                x.isEmpty() || y.isEmpty() -> return@sortedWith if (x.isEmpty() && y.isEmpty()) a - b else if (x.isEmpty()) 1 else -1
                nx != null && ny != null -> nx.compareTo(ny); nx != null -> -1; ny != null -> 1
                else -> x.lowercase().compareTo(y.lowercase())
            }
            if (k == 0) a - b else if (descending) -k else k
        }
        val all = (0 until top) + order
        return copy(cells = all.map { cells[it] }, heights = all.map { heights[it] })
    }

    /** Moves the cell names inside formulas when a row or column was put in ([by] 1) or taken out (-1) at [at]. */
    private fun shifted(at: Int, row: Boolean, by: Int): TableData = copy(cells = cells.map { r ->
        r.map { t ->
            if (!t.startsWith("=")) t else REF.replace(t) { m ->
                val ref = CellRef.parse(m.value) ?: return@replace m.value
                val k = if (row) ref.row else ref.col
                when {
                    by < 0 && k == at -> "#REF"
                    k >= at -> (if (row) ref.copy(row = k + by) else ref.copy(col = k + by)).toString()
                    else -> m.value
                }
            }
        }
    })

    /** What each cell shows: its text, or its formula worked out. */
    fun values(): List<List<String>> {
        if (cells.none { r -> r.any { it.startsWith("=") } }) return cells
        val done = HashMap<CellRef, Double>()
        val busy = HashSet<CellRef>()
        fun value(ref: CellRef): Double {
            done[ref]?.let { return it }
            if (ref.row !in 0 until rows || ref.col !in 0 until cols) throw MathException("No cell $ref")
            val t = cell(ref.row, ref.col).trim()
            if (!t.startsWith("=")) return if (t.isEmpty()) 0.0 else numberOf(t) ?: throw MathException("$ref is not a number")
            if (!busy.add(ref)) throw MathException("Goes in a circle")
            try { return work(t.drop(1), ::value).also { done[ref] = it } } finally { busy -= ref }
        }
        return cells.mapIndexed { r, row -> row.mapIndexed { c, t ->
            if (!t.startsWith("=")) t else try { MathText.number(value(CellRef(r, c)), 8) } catch (e: MathException) { "! ${e.message}" }
        } }
    }

    /** SUM and the like skip words and empty cells in their ranges; a cell named on its own must be a number. */
    private fun work(formula: String, value: (CellRef) -> Double): Double {
        if ("#REF" in formula) throw MathException("A cell it used was deleted")
        fun skips(ref: CellRef) = cell(ref.row, ref.col).trim().let { it.isEmpty() || !it.startsWith("=") && numberOf(it) == null }
        fun go(e: app.anotelly.core.model.math.Expr): Double = when (e) {
            is app.anotelly.core.model.math.Expr.Var -> value(CellRef.parse(e.name) ?: throw MathException("What is ${e.name}?"))
            is app.anotelly.core.model.math.Expr.Num -> e.v
            is app.anotelly.core.model.math.Expr.Neg -> -go(e.a)
            is app.anotelly.core.model.math.Expr.Bin -> app.anotelly.core.model.math.Expr.Bin(e.op, app.anotelly.core.model.math.Expr.Num(go(e.a)), app.anotelly.core.model.math.Expr.Num(go(e.b))).eval()
            is app.anotelly.core.model.math.Expr.Call -> {
                val many = e.name in LISTS
                val args = e.args.filterNot { many && it is app.anotelly.core.model.math.Expr.Var && CellRef.parse(it.name)?.let(::skips) == true }.map(::go)
                if (args.isEmpty() && (e.name == "sum" || e.name == "count")) 0.0 else app.anotelly.core.model.math.MathFunctions.call(e.name, args, false)
            }
        }
        val v = go(MathParser(formula, refs = true).parse())
        if (v.isNaN()) throw MathException("No value")
        return v
    }

    /** Cells as a spreadsheet pastes them: tabs between columns; or with [separator] a comma for a CSV file. */
    fun toText(separator: Char = '\t', shown: Boolean = true): String = (if (shown) values() else cells).joinToString("\n") { r ->
        r.joinToString(separator.toString()) { t -> if (t.any { it == separator || it == '"' || it == '\n' }) "\"" + t.replace("\"", "\"\"") + "\"" else t }
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_ROWS = 60
        const val MAX_COLS = 16
        const val MAX_TEXT = 500
        const val ROW_HEIGHT = 26f
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        private val REF = Regex("(?<![A-Za-z])[A-Za-z]{1,2}[0-9]{1,4}(?![0-9(])")
        private val LISTS = setOf("sum", "average", "avg", "mean", "min", "max", "count", "product", "median")

        fun empty(rows: Int, cols: Int) = TableData(List(rows) { List(cols) { "" } }, List(cols) { 1f }, List(rows) { 1f })

        fun of(e: PageElement): TableData? = e.text?.let(::decode)

        /** Null for anything that is not a sound table; short rows are filled up. */
        fun decode(text: String): TableData? = try {
            val t = json.decodeFromString(serializer(), text)
            val cols = t.widths.size
            if (t.cells.isEmpty() || cols !in 1..MAX_COLS || t.cells.size > MAX_ROWS || t.heights.size != t.cells.size || (t.widths + t.heights).any { !it.isFinite() || it <= 0f }) null
            else t.copy(cells = t.cells.map { r -> List(cols) { r.getOrElse(it) { "" }.take(MAX_TEXT) } })
        } catch (_: Exception) { null }

        /** Reads pasted spreadsheet cells or a CSV file; null when there is no table in it. */
        fun parse(text: String): TableData? {
            val body = text.trim('\n', '\r', '\uFEFF')
            if (body.isBlank()) return null
            val first = body.lineSequence().first()
            val sep = listOf('\t', ';', ',').maxByOrNull { s -> first.count { it == s } }!!.takeIf { it in first } ?: '\t'
            val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder()
            var quoted = false; var k = 0
            while (k < body.length) {
                val ch = body[k]
                when {
                    quoted -> if (ch == '"') { if (body.getOrNull(k + 1) == '"') { cell.append('"'); k++ } else quoted = false } else cell.append(ch)
                    ch == '"' && cell.isEmpty() -> quoted = true
                    ch == sep -> { row += cell.toString(); cell.clear() }
                    ch == '\r' -> Unit
                    ch == '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList() }
                    else -> cell.append(ch)
                }
                k++
            }
            row += cell.toString(); rows += row
            val cols = rows.maxOf { it.size }.coerceAtMost(MAX_COLS)
            val kept = rows.take(MAX_ROWS).map { r -> List(cols) { r.getOrElse(it) { "" }.trim().take(MAX_TEXT) } }
            return TableData(kept, List(cols) { 1f }, List(kept.size) { 1f })
        }

        /** The number in a cell as people write it: 1,200 or 12% or £4.50. */
        fun numberOf(t: String): Double? {
            val s = t.trim().trimStart('£', '$', '€', '₹', ' ').replace('−', '-')
            val pct = s.endsWith('%')
            val core = s.removeSuffix("%").trim().let { if (Regex("-?\\d{1,3}(,\\d{2,3})+(\\.\\d+)?").matches(it)) it.replace(",", "") else it }
            if (!Regex("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?").matches(core)) return null
            return core.toDoubleOrNull()?.let { if (pct) it / 100 else it }
        }
    }
}

private fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().also { it.add(to, it.removeAt(from)) }
