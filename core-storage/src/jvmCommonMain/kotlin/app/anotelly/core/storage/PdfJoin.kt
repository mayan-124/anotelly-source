package app.anotelly.core.storage

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Puts PDFs that this app has just made one after the other, copying from the disk: only where each object starts is kept in memory.
 * It understands the plain form Android's PDF writer uses (one table of objects, no packed ones). For anything else it throws before
 * the first byte is written, so another way can be tried.
 */
object PdfJoin {
    private class Part(val file: RandomAccessFile, val starts: LongArray, val ends: LongArray, val catalog: Int, val pages: Int, val count: Int)

    fun join(files: List<File>, out: OutputStream) {
        val open = ArrayList<RandomAccessFile>()
        try {
            val parts = files.map { f -> read(RandomAccessFile(f, "r").also { open += it }) }
            write(parts, out)
        } finally { open.forEach { runCatching { it.close() } } }
    }

    private fun bad(): Nothing = throw IOException("This PDF is not in the plain form")
    private fun RandomAccessFile.bytes(from: Long, to: Long): ByteArray {
        if (from < 0 || to < from || to > length() || to - from > Int.MAX_VALUE / 2) bad()
        return ByteArray((to - from).toInt()).also { seek(from); readFully(it) }
    }
    private fun ByteArray.text() = String(this, Charsets.ISO_8859_1)
    private fun number(where: String, key: String) = Regex("/$key\\s+(\\d+)").find(where)?.groupValues?.get(1)?.toIntOrNull() ?: bad()

    private fun read(f: RandomAccessFile): Part {
        val tail = f.bytes(maxOf(0L, f.length() - 2048), f.length()).text()
        val table = Regex("startxref\\s+(\\d+)\\s+%%EOF\\s*$").find(tail)?.groupValues?.get(1)?.toLongOrNull() ?: bad()
        val head = f.bytes(table, minOf(f.length(), table + 64)).text()
        val m = Regex("^xref\\s+0 (\\d+)\\s*?\\n").find(head) ?: bad()
        val n = m.groupValues[1].toInt(); val first = table + m.value.length
        val rows = f.bytes(first, first + n * 20L)
        val starts = LongArray(n) { i ->
            when (rows[i * 20 + 17].toInt().toChar()) {
                'n' -> { var v = 0L; for (k in 0 until 10) { val d = rows[i * 20 + k] - 48; if (d !in 0..9) bad(); v = v * 10 + d }; v }
                'f' -> -1L
                else -> bad()
            }
        }
        val trailer = f.bytes(first + rows.size, f.length()).text()
        if (!trailer.startsWith("trailer") || "/Prev" in trailer || "/Encrypt" in trailer) bad()
        // An object ends where the next one in the file begins, the last one at the table.
        val order = starts.filter { it >= 0 }.sorted().toLongArray()
        val ends = LongArray(n) { i -> if (starts[i] < 0) -1 else order.binarySearch(starts[i]).let { k -> if (k + 1 < order.size) order[k + 1] else table } }
        val catalog = number(trailer, "Root")
        fun obj(i: Int): String { if (i !in 1 until n || starts[i] < 0) bad(); return f.bytes(starts[i], ends[i]).text() }
        val pages = number(obj(catalog), "Pages"); val root = obj(pages)
        if ("/Parent" in root || !Regex("/Type\\s*/Pages").containsMatchIn(root)) bad()
        return Part(f, starts, ends, catalog, pages, number(root, "Count"))
    }

    private fun write(parts: List<Part>, target: OutputStream) {
        val out = BufferedOutputStream(target, 1 shl 16); var at = 0L
        fun put(b: ByteArray) { out.write(b); at += b.size }
        fun put(s: String) = put(s.toByteArray(Charsets.ISO_8859_1))
        val made = ByteArrayOutputStream(1 shl 16)
        // 1 is the catalog and 2 the tree of pages; the objects of each part follow with their numbers moved up.
        val size = 3 + parts.sumOf { it.starts.size - 1 }; val where = LongArray(size) { -1L }
        put("%PDF-1.4\n%"); put(byteArrayOf(0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 10))
        var base = 2; val kids = ArrayList<Int>()
        for (p in parts) {
            kids += p.pages + base
            // Android writes a piece or more for every stroke, a million in a very long notebook: they are read a window at a time.
            var window = ByteArray(0); var windowAt = 0L
            for (i in 1 until p.starts.size) {
                val from = p.starts[i]; val to = p.ends[i]
                if (from < 0 || i == p.catalog) continue
                if (from < windowAt || to > windowAt + window.size) { window = p.file.bytes(from, maxOf(to, minOf(p.file.length(), from + WINDOW))); windowAt = from }
                where[i + base] = at
                made.reset(); moved(window, (from - windowAt).toInt(), (to - windowAt).toInt(), i, base, if (i == p.pages) "/Parent 2 0 R\n" else "", made)
                made.writeTo(out); at += made.size()
            }
            base += p.starts.size - 1
        }
        where[2] = at; put("2 0 obj\n<</Type /Pages\n/Count ${parts.sumOf { it.count }}\n/Kids [${kids.joinToString(" ") { "$it 0 R" }}]>>\nendobj\n")
        where[1] = at; put("1 0 obj\n<</Type /Catalog\n/Pages 2 0 R>>\nendobj\n")
        val table = at
        put("xref\n0 $size\n0000000000 65535 f \n")
        val free = "0000000000 65535 f \n".toByteArray(); val row = "0000000000 00000 n \n".toByteArray()
        for (i in 1 until size) if (where[i] < 0) put(free) else { var v = where[i]; for (k in 9 downTo 0) { row[k] = (48 + v % 10).toByte(); v /= 10 }; put(row) }
        put("trailer\n<</Size $size\n/Root 1 0 R>>\nstartxref\n$table\n%%EOF\n")
        out.flush()
    }

    private const val WINDOW = 1L shl 20
    private val ENDS = BooleanArray(256).also { t -> for (c in "()<>[]{}/%") t[c.code] = true; for (c in listOf(0, 9, 10, 11, 12, 13, 32)) t[c] = true }
    private val SPACES = BooleanArray(256).also { t -> for (c in listOf(0, 9, 10, 11, 12, 13, 32)) t[c] = true }

    /**
     * Writes object [number], which lies in [b] from [start] to [end], with every "7 0 R" in it raised by [by]; [more] is put into its
     * dictionary. The data of a stream is copied as it is. What does not change is copied in one go.
     */
    private fun moved(b: ByteArray, start: Int, end: Int, number: Int, by: Int, more: String, out: ByteArrayOutputStream) {
        fun say(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun word(from: Int): Int { var k = from; while (k < end && !ENDS[b[k].toInt() and 255]) k++; return k }
        fun gap(from: Int): Int { var k = from; while (k < end && SPACES[b[k].toInt() and 255]) k++; return k }
        /** The number written there, or -1. */
        fun digits(from: Int, to: Int): Int { if (to <= from || to - from > 9) return -1; var v = 0; for (k in from until to) { val d = b[k] - 48; if (d !in 0..9) return -1; v = v * 10 + d }; return v }
        fun says(from: Int, to: Int, w: String) = to - from == w.length && w.indices.all { b[from + it].toInt() == w[it].code }
        // "7 0 obj"
        val a = word(start); val g = word(gap(a)); val o = gap(g); var i = word(o)
        if (digits(start, a) != number || !says(o, i, "obj")) bad()
        say("${number + by} 0 obj"); var kept = i; var added = more.isEmpty()
        while (i < end) {
            when (b[i].toInt().toChar()) {
                '(' -> { var deep = 0; do { when (b[i].toInt().toChar()) { '\\' -> i++; '(' -> deep++; ')' -> deep-- }; i++ } while (deep > 0 && i < end); i = minOf(i, end) }
                '<' -> if (i + 1 < end && b[i + 1].toInt().toChar() == '<') { i += 2; if (!added) { out.write(b, kept, i - kept); kept = i; say(more); added = true } }
                    else { while (i < end && b[i].toInt().toChar() != '>') i++ }
                '/' -> i = word(i + 1)
                else -> {
                    val e = word(i)
                    if (e == i) { i++; continue }
                    if (says(i, e, "stream")) break
                    val n = if (b[i] in 48..57) digits(i, e) else -1
                    if (n >= 0) {
                        val s = gap(e); val e2 = word(s); val r = gap(e2)
                        if (s > e && digits(s, e2) >= 0 && r > e2 && says(r, word(r), "R")) { out.write(b, kept, i - kept); say((n + by).toString()); kept = e; i = r + 1; continue }
                    }
                    i = e
                }
            }
        }
        out.write(b, kept, end - kept)
    }
}
