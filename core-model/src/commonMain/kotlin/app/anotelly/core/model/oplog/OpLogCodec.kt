package app.anotelly.core.model.oplog

import app.anotelly.core.model.Asset
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.ByteReader
import app.anotelly.core.model.format.ByteWriter
import app.anotelly.core.model.format.Crc32
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.format.UnsupportedFormatVersionException

/**
 * Operation log encoding, version 1 (op types 8–12 and trailing fields on 3 and 6 added with note format 2).
 *
 * ```
 * log     := magic "ANOL" | logVersion u8 | frame*
 * frame   := length varuint | entry | crc32(entry) int32 LE
 * entry   := opType u8 | deviceId str | counter varulong | timestampMs varulong | opBody
 * ```
 *
 * Frames are self-contained, so a log cut short by a crash loses only the last partial frame,
 * and a frame with a bad CRC is skipped. Unknown op types are kept as [Operation.Unknown].
 * Inside a known body, trailing bytes after the known fields are ignored (room for new fields).
 */
object OpLogCodec {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'N'.code.toByte(), 'O'.code.toByte(), 'L'.code.toByte())
    const val LOG_VERSION = 1

    private const val T_ADD_STROKE = 1
    private const val T_ERASE_STROKE = 2
    private const val T_ADD_PAGE = 3
    private const val T_MOVE_PAGE = 4
    private const val T_DELETE_PAGE = 5
    private const val T_SET_TEMPLATE = 6
    private const val T_EDIT_META = 7
    private const val T_PUT_ELEMENT = 8
    private const val T_REMOVE_ELEMENT = 9
    private const val T_PUT_CARD = 10
    private const val T_REMOVE_CARD = 11
    private const val T_PUT_ASSET = 12
    /** History marker, added with undo history (note format unchanged: older readers keep it as Unknown). */
    private const val T_HISTORY_MARK = 13
    /** Changes one page's size (depth batch A; older readers keep it as Unknown and keep the old size). */
    private const val T_SET_PAGE_SIZE = 14
    /** Changes one page's paper colour (older readers keep it as Unknown and show the normal paper). */
    private const val T_SET_PAGE_PAPER = 15

    class DecodeResult(val entries: List<OpLogEntry>, val damaged: Boolean, val skippedFrames: Int)

    fun encodeLog(entries: List<OpLogEntry>): ByteArray {
        val w = ByteWriter()
        w.bytes(MAGIC)
        w.byte(LOG_VERSION)
        for (e in entries) w.bytes(encodeFrame(e))
        return w.toByteArray()
    }

    fun decodeLog(bytes: ByteArray): DecodeResult {
        val r = ByteReader(bytes)
        try {
            if (!r.bytes(4).contentEquals(MAGIC)) return DecodeResult(emptyList(), true, 0)
            val v = r.byte()
            if (v > LOG_VERSION) throw UnsupportedFormatVersionException(v, LOG_VERSION)
        } catch (e: FormatException) {
            return DecodeResult(emptyList(), true, 0)
        }
        val out = ArrayList<OpLogEntry>()
        var damaged = false
        var skipped = 0
        while (!r.atEnd) {
            when (val f = readFrame(r)) {
                is Frame.Ok -> out += f.entry
                Frame.BadCrc -> { damaged = true; skipped++ }
                Frame.Truncated -> { damaged = true; skipped++; break }
            }
        }
        return DecodeResult(out, damaged, skipped)
    }

    /** One framed entry (length + entry + CRC); this is what the database stores per row. */
    fun encodeFrame(e: OpLogEntry): ByteArray {
        val body = encodeEntry(e)
        val w = ByteWriter(body.size + 10)
        w.varUInt(body.size)
        w.bytes(body)
        w.intLE(Crc32.of(body))
        return w.toByteArray()
    }

    /** Decodes a single framed entry, or null if it is damaged. */
    fun decodeFrame(bytes: ByteArray): OpLogEntry? = (readFrame(ByteReader(bytes)) as? Frame.Ok)?.entry

    private sealed interface Frame {
        class Ok(val entry: OpLogEntry) : Frame
        data object BadCrc : Frame
        data object Truncated : Frame
    }

    private fun readFrame(r: ByteReader): Frame = try {
        val len = r.varUInt()
        if (len + 4 > r.remaining) {
            Frame.Truncated
        } else {
            val body = r.bytes(len)
            val crc = r.intLE()
            if (crc != Crc32.of(body)) Frame.BadCrc
            else try {
                Frame.Ok(decodeEntry(body))
            } catch (e: FormatException) {
                Frame.BadCrc
            }
        }
    } catch (e: FormatException) {
        Frame.Truncated
    }

    fun encodeEntry(e: OpLogEntry): ByteArray {
        val w = ByteWriter()
        w.byte(typeOf(e.op))
        w.string(e.deviceId)
        w.varULong(e.counter)
        w.varULong(e.timestampMs)
        writeBody(w, e.op)
        return w.toByteArray()
    }

    private fun typeOf(op: Operation): Int = when (op) {
        is Operation.AddStroke -> T_ADD_STROKE
        is Operation.EraseStroke -> T_ERASE_STROKE
        is Operation.AddPage -> T_ADD_PAGE
        is Operation.MovePage -> T_MOVE_PAGE
        is Operation.DeletePage -> T_DELETE_PAGE
        is Operation.SetPageTemplate -> T_SET_TEMPLATE
        is Operation.EditMeta -> T_EDIT_META
        is Operation.PutElement -> T_PUT_ELEMENT
        is Operation.RemoveElement -> T_REMOVE_ELEMENT
        is Operation.PutCard -> T_PUT_CARD
        is Operation.RemoveCard -> T_REMOVE_CARD
        is Operation.PutAsset -> T_PUT_ASSET
        is Operation.HistoryMark -> T_HISTORY_MARK
        is Operation.SetPageSize -> T_SET_PAGE_SIZE
        is Operation.SetPagePaper -> T_SET_PAGE_PAPER
        is Operation.Unknown -> op.type
    }

    private fun writeBody(w: ByteWriter, op: Operation) {
        when (op) {
            is Operation.AddStroke -> {
                w.string(op.pageId)
                val s = StrokeCodec.encodeStroke(op.stroke)
                w.varUInt(s.size); w.bytes(s)
                w.varUInt(op.index + 1) // format 2 trailing field: 0 = on top
            }
            is Operation.EraseStroke -> { w.string(op.pageId); w.string(op.strokeId) }
            is Operation.AddPage -> {
                val p = op.page
                w.string(p.id); w.string(p.template.id); w.floatLE(p.width); w.floatLE(p.height)
                w.varSInt(p.pdfPageIndex ?: -1)
                w.varUInt(op.index)
                optString(w, p.background) // format 2 trailing field
                if (p.paper != null) optString(w, MetaKeys.paperValue(p.paper)) // minor 3 trailing field
            }
            is Operation.MovePage -> { w.string(op.pageId); w.varUInt(op.toIndex) }
            is Operation.DeletePage -> w.string(op.pageId)
            is Operation.SetPageTemplate -> { w.string(op.pageId); w.string(op.template.id); optString(w, op.background) }
            is Operation.EditMeta -> {
                w.string(op.key)
                w.byte(if (op.value == null) 0 else 1)
                if (op.value != null) w.string(op.value)
            }
            is Operation.PutElement -> { w.string(op.pageId); w.string(PageElement.encode(op.element)) }
            is Operation.RemoveElement -> { w.string(op.pageId); w.string(op.elementId) }
            is Operation.PutCard -> w.string(Flashcard.encode(op.card))
            is Operation.RemoveCard -> w.string(op.cardId)
            is Operation.PutAsset -> {
                w.string(op.asset.id); w.string(op.asset.mime)
                w.varUInt(op.asset.bytes.size); w.bytes(op.asset.bytes)
            }
            is Operation.HistoryMark -> {
                w.byte(op.action.code)
                w.string(op.kind.id)
                w.string(op.label)
                w.varUInt(op.count)
                // The inverse operations, each as type + length + body. A mark never holds a mark.
                val inner = op.inverse.filter { it !is Operation.HistoryMark }
                w.varUInt(inner.size)
                for (i in inner) {
                    val b = ByteWriter().also { writeBody(it, i) }.toByteArray()
                    w.byte(typeOf(i)); w.varUInt(b.size); w.bytes(b)
                }
            }
            is Operation.SetPageSize -> { w.string(op.pageId); w.floatLE(op.width); w.floatLE(op.height) }
            is Operation.SetPagePaper -> { w.string(op.pageId); optString(w, MetaKeys.paperValue(op.paper)) }
            is Operation.Unknown -> w.bytes(op.body)
        }
    }

    /** Optional trailing string: absent (an older writer) or hasValue u8 + str. */
    private fun optString(w: ByteWriter, v: String?) {
        w.byte(if (v == null) 0 else 1)
        if (v != null) w.string(v)
    }

    private fun readOptString(r: ByteReader): String? {
        if (r.atEnd) return null
        return if (r.byte() == 1) r.string() else null
    }

    fun decodeEntry(bytes: ByteArray): OpLogEntry {
        val r = ByteReader(bytes)
        val type = r.byte()
        val device = r.string()
        val counter = r.varULong()
        val ts = r.varULong()
        val op = readBody(type, r)
        // Trailing bytes of a known op are fields added by a newer writer: ignored.
        return OpLogEntry(device, counter, ts, op)
    }

    private fun readBody(type: Int, r: ByteReader): Operation {
        return when (type) {
            T_HISTORY_MARK -> {
                val action = HistoryAction.fromCode(r.byte()) ?: throw FormatException("Unknown history action")
                val kind = HistoryKind.fromId(r.string())
                val label = r.string()
                val count = r.varUInt()
                val n = r.varUInt()
                val inverse = ArrayList<Operation>(minOf(n, 1024))
                repeat(n) {
                    val t = r.byte()
                    val len = r.varUInt()
                    val inner = ByteReader(r.bytes(len))
                    // A mark inside a mark is not written; an unreadable inverse step invalidates the mark.
                    inverse += if (t == T_HISTORY_MARK) throw FormatException("Nested history mark") else readBody(t, inner)
                }
                Operation.HistoryMark(action, kind, label, count, inverse)
            }
            T_ADD_STROKE -> {
                val page = r.string()
                val len = r.varUInt()
                val body = r.bytes(len)
                val index = if (r.atEnd) -1 else r.varUInt() - 1
                Operation.AddStroke(page, StrokeCodec.decodeStroke(ByteReader(body)), index)
            }
            T_ERASE_STROKE -> Operation.EraseStroke(r.string(), r.string())
            T_ADD_PAGE -> {
                val id = r.string()
                val tpl = Template.fromId(r.string())
                val w = r.floatLE()
                val h = r.floatLE()
                val pdf = r.varSInt().takeIf { it >= 0 }
                val index = r.varUInt()
                Operation.AddPage(PageInfo(id, tpl, w, h, pdf, background = readOptString(r), paper = MetaKeys.paperOf(readOptString(r))), index)
            }
            T_MOVE_PAGE -> Operation.MovePage(r.string(), r.varUInt())
            T_DELETE_PAGE -> Operation.DeletePage(r.string())
            T_SET_TEMPLATE -> Operation.SetPageTemplate(r.string(), Template.fromId(r.string()), readOptString(r))
            T_EDIT_META -> {
                val key = r.string()
                val has = r.byte() == 1
                Operation.EditMeta(key, if (has) r.string() else null)
            }
            T_PUT_ELEMENT -> {
                val page = r.string()
                val text = r.string()
                val element = try {
                    PageElement.decode(text)
                } catch (e: Exception) {
                    throw FormatException("Bad element: ${e.message}")
                }
                Operation.PutElement(page, element)
            }
            T_REMOVE_ELEMENT -> Operation.RemoveElement(r.string(), r.string())
            T_PUT_CARD -> {
                val text = r.string()
                Operation.PutCard(
                    try { Flashcard.decode(text) } catch (e: Exception) { throw FormatException("Bad card: ${e.message}") },
                )
            }
            T_REMOVE_CARD -> Operation.RemoveCard(r.string())
            T_PUT_ASSET -> {
                val id = r.string()
                val mime = r.string()
                Operation.PutAsset(Asset(id, mime, r.bytes(r.varUInt())))
            }
            T_SET_PAGE_SIZE -> Operation.SetPageSize(r.string(), r.floatLE(), r.floatLE())
            T_SET_PAGE_PAPER -> Operation.SetPagePaper(r.string(), MetaKeys.paperOf(readOptString(r)))
            else -> Operation.Unknown(type, r.bytes(r.remaining))
        }
    }
}
