package app.anotelly.core.storage

import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * A place two devices can both reach: a cloud folder, or the PC over Wi-Fi. Paths use `/`. Files are written once and never changed, except
 * a device's own small records. Calls block.
 */
interface SyncPlace {
    /** Names directly in [dir]; empty when it does not exist. */
    fun list(dir: String): List<String>
    fun read(path: String): ByteArray?
    /** The file is there whole or not at all. */
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
    fun close() {}
}

/** The database, one block at a time on its own thread. */
interface StoreAccess { suspend fun <T> use(block: NoteStore.() -> T): T }

data class SyncReport(val sent: Int = 0, val received: Int = 0, val waiting: List<String> = emptyList(), val failed: List<String> = emptyList(), val changedShelf: Boolean = false)

/** Two logs of one notebook as one, the same on every device whatever order they arrived in (docs/features/sync.md). */
object LogMerge {
    /**
     * Edits in the order of their times; each device's own edits keep their order even when its clock was set back. A page deleted on one
     * device that another device wrote on afterwards stays.
     */
    fun merge(entries: Collection<OpLogEntry>): List<OpLogEntry> {
        class Timed(val e: OpLogEntry, val at: Long)
        val all = ArrayList<Timed>(entries.size)
        for ((_, own) in entries.distinctBy { it.deviceId to it.counter }.groupBy { it.deviceId }) {
            var at = Long.MIN_VALUE
            for (e in own.sortedBy { it.counter }) { at = maxOf(at, e.timestampMs); all += Timed(e, at) }
        }
        all.sortWith(compareBy<Timed> { it.at }.thenBy { it.e.deviceId }.thenBy { it.e.counter })
        val written = HashMap<String, MutableList<Timed>>()
        for (t in all) pageWritten(t.e.op)?.let { written.getOrPut(it) { ArrayList() } += t }
        return all.filterNot { t -> (t.e.op as? Operation.DeletePage)?.let { d -> written[d.pageId]?.any { it.e.deviceId != t.e.deviceId && it.at > t.at } } == true }.map { it.e }
    }

    private fun pageWritten(op: Operation): String? = when (op) { is Operation.AddStroke -> op.pageId; is Operation.PutElement -> op.pageId; else -> null }

    fun replay(id: String, created: Long, log: List<OpLogEntry>): NotebookState = NotebookState.replay(NotebookMeta(id, "Untitled", created, created), log)
}

/**
 * One sync with one [place]. Each device writes only files with its own id in the name:
 * ```
 * anotelly.txt                       marks the folder
 * devices/<device>.json              its name and a token
 * shelf/<device>.json                folders, Trash and other things that are not in a notebook, each with its time
 * books/<notebook>/<device>-<n>.ops  a run of edits
 * books/<notebook>/<size>.pdf        the PDF behind the pages
 * ```
 */
class SyncEngine(
    private val store: StoreAccess, private val place: SyncPlace, private val deviceName: String, private val clock: () -> Long,
    /** Notebooks that must not be touched now, because they are open. Asked on the storage thread. */
    private val inUse: (String) -> Boolean,
    /** Notebooks the user keeps on this device only. */
    private val keepHere: Set<String> = emptySet(),
    private val readPdf: (String) -> ByteArray? = { null }, private val writePdf: (String, ByteArray) -> Unit = { _, _ -> }, private val hasPdf: (String) -> Boolean = { false },
    private val cover: ((SnapshotData) -> ByteArray?)? = null,
    private val progress: (String) -> Unit = {},
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun run(): SyncReport {
        if (place.read(FLAG) == null) place.write(FLAG, "Anotelly sync folder, format 1. Please do not change the files in here.\n".encodeToByteArray())
        else if (place.read(FLAG)!!.decodeToString().let { "format" in it && "format 1" !in it }) throw SyncException("This folder was written by a newer Anotelly. Update this device first.")
        val me = device()
        val shelf = shelf(me)
        var sent = 0; var received = 0
        val waiting = ArrayList<String>(); val failed = ArrayList<String>()
        val local = store.use { (notebooks() + trashed()).associate { it.id to it.title } }
        val sealed = store.use { sealedIds() }
        val gone = shelf.second
        for (id in (local.keys + place.list("books")).distinct()) {
            if (id in keepHere || id in sealed || id in gone || !SAFE.matches(id)) continue
            try {
                progress(local[id] ?: "New notebook")
                if (id in local) sent += send(me, id)
                when (val n = receive(me, id)) { -1 -> waiting += local[id] ?: id; else -> received += n }
                pdf(id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: SyncException) { throw e } catch (_: IncompleteNotebook) { } catch (e: Exception) { failed += local[id] ?: "a new notebook" }
        }
        return SyncReport(sent, received, waiting, failed, shelf.first || received > 0)
    }

    /** This device's id in the folder. A copy of this database on another device would share the id, so then a new one is taken. */
    private suspend fun device(): String {
        var me = store.use { deviceId }
        val seen = place.read("devices/$me.json")?.let { runCatching { json.parseToJsonElement(it.decodeToString()).jsonObject["token"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
        val mine = store.use { getSetting("sync.token") }
        if (seen != null && mine != null && seen != mine) me = store.use { renewDeviceId() }
        val token = newId()
        // The folder first: were it the other way round, a folder that cannot be written would make this look like a copy next time.
        place.write("devices/$me.json", buildJsonObject { put("name", deviceName); put("token", token); put("seen", clock()) }.toString().encodeToByteArray())
        store.use { putSetting("sync.token", token) }
        return me
    }

    suspend fun devices(): List<Pair<String, Long>> = place.list("devices").mapNotNull { n ->
        runCatching { json.parseToJsonElement(place.read("devices/$n")!!.decodeToString()).jsonObject.let { (it["name"]?.jsonPrimitive?.contentOrNull ?: "Device") to (it["seen"]?.jsonPrimitive?.longOrNull ?: 0L) } }.getOrNull()
    }.sortedByDescending { it.second }

    // ---- Notebooks ----

    private suspend fun send(me: String, id: String): Int {
        val key = "sync.out.$id"
        val (after, out) = store.use {
            val last = getSetting(key)?.toLongOrNull()
            // The first time everything goes, whoever made it; later only what this device added.
            val new = opLog(id).filter { it.op !is Operation.HistoryMark && (last == null || it.deviceId == deviceId && it.counter > last) }
            (maxOwnCounter(id) to new)
        }
        if (out.isEmpty()) { if (after != null) store.use { if (getSetting(key) == null) putSetting(key, after.toString()) }; return 0 }
        val name = "$me-${clock().toString(36)}-${newId().take(6)}.ops"
        // In runs of a few megabytes: a cloud app copies small files sooner, and a phone holds one at a time.
        var from = 0; var part = 0
        while (from < out.size) {
            var size = 0L; var to = from
            while (to < out.size && (to == from || size < PART)) { size += weight(out[to].op); to++ }
            place.write("books/$id/" + if (part == 0) name else name.removeSuffix(".ops") + "-$part.ops", OpLogCodec.encodeLog(out.subList(from, to)))
            from = to; part++
        }
        store.use { putSetting(key, (after ?: 0L).toString()) }
        return out.size
    }

    private fun weight(op: Operation): Long = when (op) { is Operation.PutAsset -> op.asset.bytes.size.toLong(); is Operation.AddStroke -> op.stroke.points.size * 12L; else -> 200L }

    /** How many edits came, or -1 when the notebook is open and has to wait. */
    private suspend fun receive(me: String, id: String): Int {
        val names = place.list("books/$id").filter { it.endsWith(".ops") && !it.startsWith("$me-") }
        val key = "sync.in.$id"
        val done = store.use { getSetting(key) }.orEmpty().split('\n').toHashSet()
        val new = names.filter { it !in done }
        if (new.isEmpty()) return 0
        val came = ArrayList<OpLogEntry>(); val read = ArrayList<String>()
        for (n in new) {
            val bytes = place.read("books/$id/$n") ?: continue
            val log = OpLogCodec.decodeLog(bytes)
            // Half a file is a cloud app still copying: next time.
            if (log.skippedFrames > 0 || log.entries.isEmpty()) continue
            came += log.entries; read += n
        }
        if (read.isEmpty()) return 0
        val result = store.use {
            if (inUse(id)) return@use -1 to null
            val state = mergeInto(id, came)
            putSetting(key, (done + read).filter { it in names }.joinToString("\n"))
            state
        }
        result.second?.let { s -> cover?.let { draw -> store.use { if (!inUse(id)) setCover(id, draw(s)) } } }
        return result.first
    }

    private suspend fun pdf(id: String) {
        val meta = store.use { summary(id)?.let { runCatching { load(id, lazy = true).state.meta.pdf }.getOrNull() } } ?: return
        val there = place.list("books/$id").firstOrNull { it.endsWith(".pdf") }
        if (hasPdf(id)) { if (there == null) readPdf(id)?.let { place.write("books/$id/${it.size}.pdf", it) } }
        else if (there != null) place.read("books/$id/$there")?.let { b -> if (b.size.toString() == there.removeSuffix(".pdf") && meta.pageCount > 0) writePdf(id, b) }
    }

    // ---- Folders, Trash ----

    /** Each thing with its value and the time it was last changed; the later change wins. First: something here changed; second: notebooks deleted for good. */
    private suspend fun shelf(me: String): Pair<Boolean, Set<String>> {
        val now = clock()
        val (known, current) = store.use { parse(getSetting("sync.shelf")) to shelfNow() }
        val mine = LinkedHashMap(known)
        for ((k, v) in current) if (mine[k]?.first != v) mine[k] = v to now
        for (k in known.keys) if (k !in current && known.getValue(k).first != null) mine[k] = (if (k.startsWith("trash:") && store.use { summary(k.substringAfter(':')) } == null) GONE else null) to now
        val all = LinkedHashMap(mine)
        for (f in place.list("shelf")) if (f != "$me.json") for ((k, v) in parse(place.read("shelf/$f")?.decodeToString())) {
            val have = all[k]
            if (have == null || v.second > have.second || v.second == have.second && (v.first ?: "") > (have.first ?: "")) all[k] = v
        }
        val changed = all.filter { (k, v) -> k in current && current[k] != v.first || k !in current && v.first != null && !(v.first == GONE && store.use { summary(k.substringAfter(':')) } == null) }
        if (changed.isNotEmpty()) store.use { applyShelf(changed.mapValues { it.value.first }, GONE) { inUse(it) } }
        val text = write(all)
        store.use { putSetting("sync.shelf", text) }
        if (place.read("shelf/$me.json")?.decodeToString() != text) place.write("shelf/$me.json", text.encodeToByteArray())
        return changed.isNotEmpty() to all.filter { it.value.first == GONE }.keys.mapTo(HashSet()) { it.substringAfter(':') }
    }

    private fun parse(t: String?): Map<String, Pair<String?, Long>> = if (t.isNullOrBlank()) emptyMap() else runCatching {
        json.parseToJsonElement(t).jsonObject.mapNotNull { (k, v) -> (v as? JsonObject)?.let { o -> k to ((o["v"] as? JsonPrimitive)?.contentOrNull to (o["t"]?.jsonPrimitive?.longOrNull ?: 0L)) } }.toMap()
    }.getOrDefault(emptyMap())

    private fun write(m: Map<String, Pair<String?, Long>>) = buildJsonObject { for ((k, v) in m.entries.sortedBy { it.key }) put(k, buildJsonObject { put("v", v.first); put("t", v.second) }) }.toString()

    companion object {
        private const val FLAG = "anotelly.txt"
        private const val GONE = "gone"
        private const val PART = 4_000_000L
        private val SAFE = Regex("[A-Za-z0-9_-]{1,100}")
    }
}

/** The first files of a notebook are still on their way. */
internal class IncompleteNotebook : Exception()

class SyncException(message: String) : Exception(message)
