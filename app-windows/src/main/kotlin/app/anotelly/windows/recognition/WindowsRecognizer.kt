package app.anotelly.windows.recognition

import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.RecognitionException
import app.anotelly.core.ink.recognition.RecognitionLanguage
import app.anotelly.core.ink.recognition.RecognitionRequest
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** One recogniser Windows lists in the registry. */
data class SystemRecognizer(val clsid: String, val dll: String, val languages: List<String>)

/**
 * The handwriting recogniser built into Windows, through the flat C API (`recapis.h`) and JNA.
 * Which DLL and class to use is read from the registry. All native calls run on one thread.
 */
class WindowsRecognizer(
    private val installed: List<SystemRecognizer> = readRegistry(),
) : HandwritingRecognizer {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-recognizer").apply { isDaemon = true } }
        .asCoroutineDispatcher()

    private class Engine(val library: NativeLibrary, val handle: Pointer)

    private val engines = HashMap<String, Engine>()

    override val languages: List<RecognitionLanguage> =
        installed.flatMap { it.languages }.distinct().map { RecognitionLanguage(it, Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH)) }
            .sortedBy { it.label }

    override val downloadable = false

    private fun find(tag: String) = installed.firstOrNull { r -> r.languages.any { it.equals(tag, ignoreCase = true) } }

    override suspend fun modelState(tag: String): ModelState =
        if (find(tag) != null) ModelState.Ready else ModelState.Unavailable(MISSING)

    override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
        val info = find(tag) ?: throw RecognitionException(MISSING)
        return withContext(thread) {
            try {
                read(engine(info), request)
            } catch (e: UnsatisfiedLinkError) {
                throw RecognitionException("The Windows handwriting recogniser could not be loaded: ${e.message}")
            }
        }
    }

    private fun engine(info: SystemRecognizer): Engine = engines.getOrPut(info.clsid) {
        val library = NativeLibrary.getInstance(info.dll)
        val clsid = Memory(16)
        putGuid(clsid, 0, info.clsid)
        val out = PointerByReference()
        library.check("CreateRecognizer", clsid, out)
        Engine(library, out.value)
    }

    private fun read(engine: Engine, request: RecognitionRequest): List<String> {
        val lib = engine.library
        val strokes = request.strokes.filter { it.points.size > 0 }
        if (strokes.isEmpty()) return emptyList()
        val contextRef = PointerByReference()
        lib.check("CreateContext", engine.handle, contextRef)
        val context = contextRef.value
        var wordList: Pointer? = null
        try {
            if (request.preContext.isNotBlank()) {
                val before = wide(request.preContext + " ")
                // A hint only: carry on if this recogniser refuses it.
                lib.call("SetTextContext", context, request.preContext.length + 1, before, 0, wide(""))
            }
            if (request.words.isNotEmpty()) {
                val list = PointerByReference()
                // A double-null-terminated list of words.
                val buffer = wide(request.words.joinToString("\u0000") + "\u0000")
                if (lib.call("MakeWordList", engine.handle, buffer, list) >= 0) {
                    wordList = list.value
                    lib.call("SetWordList", context, list.value)
                }
            }
            val identity = Memory(24).apply { clear(); setFloat(0, 1f); setFloat(12, 1f) }
            for (stroke in strokes) {
                val p = stroke.points
                val packets = Memory(p.size * 8L)
                for (i in 0 until p.size) {
                    // Page points to HIMETRIC (0.01 mm).
                    packets.setInt(i * 8L, (p.x(i) * HIMETRIC_PER_POINT).roundToInt())
                    packets.setInt(i * 8L + 4, (p.y(i) * HIMETRIC_PER_POINT).roundToInt())
                }
                lib.check("AddStroke", context, packetDescription, packets.size().toInt(), packets, identity)
            }
            val processed = lib.call("Process", context, IntByReference())
            if (processed < 0) return emptyList()
            return (listOfNotNull(best(lib, context)) + alternates(lib, context)).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        } finally {
            lib.call("DestroyContext", context)
            wordList?.let { lib.call("DestroyWordList", it) }
        }
    }

    private fun best(lib: NativeLibrary, context: Pointer): String? {
        val text = Memory(4096)
        val size = IntByReference(2047)
        if (lib.call("GetBestResultString", context, size, text) < 0) return null
        return String(text.getCharArray(0, size.value)).replace("\u0000", "")
    }

    /**
     * Other readings from the lattice (`RECO_LATTICE`, 64-bit layout): the best path with one of
     * its columns read differently.
     */
    private fun alternates(lib: NativeLibrary, context: Pointer): List<String> {
        val ref = PointerByReference()
        if (lib.call("GetLatticePtr", context, ref) < 0) return emptyList()
        val lattice = ref.value ?: return emptyList()
        val columnCount = lattice.getInt(0)
        val columns = lattice.getPointer(8) ?: return emptyList()
        val bestCount = lattice.getInt(32)
        val bestColumns = lattice.getPointer(40) ?: return emptyList()
        val bestIndexes = lattice.getPointer(48) ?: return emptyList()
        if (columnCount !in 1..4096 || bestCount !in 1..columnCount) return emptyList()

        class Choice(val text: String, val next: Int, val score: Int)
        val path = (0 until bestCount).map { k ->
            val column = bestColumns.getInt(4L * k)
            val base = column * COLUMN_SIZE
            val count = columns.getInt(base + 40).coerceIn(0, 64)
            val elements = columns.getPointer(base + 48)
            val choices = (0 until count).map { i ->
                val at = i * ELEMENT_SIZE
                val type = elements.getShort(at + 4).toInt()
                val data = elements.getPointer(at + 8)
                val text = if (type == 0 && data != null) data.getWideString(0) else if (data != null) data.getChar(0).toString() else ""
                Choice(text, elements.getInt(at + 16), elements.getInt(at))
            }
            choices to bestIndexes.getInt(4L * k)
        }
        val bestTexts = path.map { (choices, i) -> choices.getOrNull(i)?.text.orEmpty() }
        val out = ArrayList<Pair<Int, String>>()
        path.forEachIndexed { k, (choices, chosen) ->
            val keeps = choices.getOrNull(chosen)?.next ?: return@forEachIndexed
            choices.forEachIndexed { i, c ->
                if (i != chosen && c.next == keeps) {
                    val words = bestTexts.toMutableList().also { it[k] = c.text }
                    out += c.score to words.joinToString(" ").replace(Regex("\\s+"), " ")
                }
            }
        }
        // Scores are costs: smaller is better.
        return out.sortedBy { it.first }.map { it.second }
    }

    // Fields, not locals: the description points at the properties, so both must outlive every call.
    private val packetProperties: Memory by lazy {
        // PACKET_PROPERTY[2]: GUID, logical min, logical max, units, resolution (32 bytes each).
        val props = Memory(64).apply { clear() }
        listOf("598A6A8F-52C0-4BA0-93AF-AF357411A561", "B53F9F75-04E0-4498-A7EE-C30DBB5A9011").forEachIndexed { i, guid ->
            val at = i * 32L
            putGuid(props, at, guid)
            props.setInt(at + 16, Int.MIN_VALUE)
            props.setInt(at + 20, Int.MAX_VALUE)
            props.setInt(at + 24, 2) // centimetres
            props.setFloat(at + 28, 1000f)
        }
        props
    }

    private val packetDescription: Memory by lazy {
        Memory(40).apply { clear(); setInt(0, 8); setInt(4, 2); setPointer(8, packetProperties) }
    }

    private fun NativeLibrary.call(name: String, vararg args: Any?): Int = getFunction(name).invokeInt(args)

    private fun NativeLibrary.check(name: String, vararg args: Any?) {
        val hr = call(name, *args)
        if (hr < 0) throw RecognitionException("Windows handwriting: $name failed (0x${Integer.toHexString(hr)})")
    }

    private fun wide(text: String) = Memory((text.length + 1) * 2L).apply {
        write(0, text.toCharArray(), 0, text.length)
        setShort(text.length * 2L, 0)
    }

    private fun putGuid(m: Memory, at: Long, text: String) {
        val u = UUID.fromString(text.trim('{', '}'))
        val hi = u.mostSignificantBits
        val lo = u.leastSignificantBits
        m.setInt(at, (hi ushr 32).toInt())
        m.setShort(at + 4, (hi ushr 16).toInt().toShort())
        m.setShort(at + 6, hi.toInt().toShort())
        for (i in 0 until 8) m.setByte(at + 8 + i, (lo ushr (56 - 8 * i)).toInt().toByte())
    }

    companion object {
        private const val HIMETRIC_PER_POINT = 2540f / 72f
        private const val COLUMN_SIZE = 56L
        private const val ELEMENT_SIZE = 40L
        private const val KEY = "SOFTWARE\\Microsoft\\TPG\\System Recognizers"
        private const val MISSING = "Windows has no handwriting recogniser for this language. Add it in Settings > Time & language > " +
            "Language & region: choose the language, then its handwriting feature."

        /** The installed recognisers that read a language (gesture recognisers list none). */
        fun readRegistry(): List<SystemRecognizer> = runCatching {
            Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, KEY).mapNotNull { clsid ->
                runCatching {
                    val path = "$KEY\\$clsid"
                    val languages = Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, path, "Languages")
                        .split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    val dll = Kernel32Util.expandEnvironmentStrings(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, path, "Recognizer dll"))
                    SystemRecognizer(clsid, dll, languages).takeIf { languages.isNotEmpty() }
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }
}
