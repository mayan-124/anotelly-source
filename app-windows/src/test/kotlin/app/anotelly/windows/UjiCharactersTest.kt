package app.anotelly.windows

import app.anotelly.core.model.*
import app.anotelly.core.storage.RecognitionSample
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.test.*

/** Windows development only. No model training, lab directory writes or app dependency. */
internal object UjiCharacters {
    private val id = Regex("(trn|tst)_(UJI|UPV)_W([0-9]{2})-(01|02)")
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    fun parse(lines: Sequence<String>): List<RecognitionSample> {
        val input = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") }.iterator()
        fun fields(name: String): List<String> {
            require(input.hasNext())
            val row = input.next().split(Regex("\\s+"))
            require(row.first() == name)
            return row.drop(1)
        }
        val writers = mutableMapOf<String, Pair<Boolean, String>>()
        val seen = mutableSetOf<Triple<String, String, String>>()
        val hashes = mutableSetOf<String>()
        return buildList {
            while (input.hasNext()) {
                val header = fields("WORD")
                require(header.size == 2 && header.first().length == 1)
                val (partition, site, writer, repetition) = requireNotNull(id.matchEntire(header[1])).destructured
                require(writer.toInt() in 1..60)
                val held = partition == "tst"
                require(writers.getOrPut(writer) { held to site } == (held to site))
                val label = header.first()
                require(seen.add(Triple(writer, label, repetition)))
                val units = if (site == "UJI") 100f else 152f
                val fingerprint = StringBuilder()
                val count = fields("NUMSTROKES").single().toInt()
                require(count in 1..5)
                val strokes = List(count) { stroke ->
                    val data = fields("POINTS")
                    val n = data.first().toInt()
                    require(n in 1..100000 && data.size == 2 + 2*n && data[1] == "#")
                    val points = StrokePoints.Builder()
                    fingerprint.append('|')
                    repeat(n) { i ->
                        val x = data[2+i*2].toInt()
                        val y = data[3+i*2].toInt()
                        fingerprint.append(x).append(',').append(y).append(';')
                        // Document units at 96 dpi. Source contains no event times.
                        points.add(x / units * (96f / 25.4f), y / units * (96f / 25.4f), 0.5f, timeMs = 0)
                    }
                    Stroke("uji-$size-$stroke", BrushSpec("pen", -1, 1f), points.build())
                }
                require(hashes.add(digest(fingerprint.toString().toByteArray())))
                add(RecognitionSample("uji-$writer", held, "en-US", label, false, strokes))
            }
        }.also { require(it.isNotEmpty()) }
    }

    /** Publish the source and converted split identity once, then reject drift before scoring. */
    fun freeze(source: File, manifest: File): List<RecognitionSample> {
        require(source.length() in 1..10_000_000)
        val raw = source.readBytes()
        val samples = parse(raw.decodeToString(throwOnInvalidSequence = true).lineSequence())
        val writers = samples.groupBy { it.session }
        require(writers.size == 60 && writers.values.count { it.first().heldOut } == 20)
        val classes = samples.map { it.label }.toSet()
        require(classes.size == 97 && writers.values.all { group ->
            group.size == 194 && group.map { it.label }.toSet() == classes
        })
        val report = buildString {
            appendLine("uji-v1 " + digest(raw))
            for (sample in samples) {
                val ink = app.anotelly.core.model.format.StrokeCodec.encode(sample.strokes)
                val hash = digest(sample.label.toByteArray() + ink)
                appendLine("${sample.session} ${sample.heldOut} $hash")
            }
        }
        verifyOrCreate(manifest, report)
        return samples
    }

    fun verifyOrCreate(manifest: File, report: String) {
        if (!manifest.exists()) Files.write(manifest.toPath(), report.toByteArray(), StandardOpenOption.CREATE_NEW)
        require(manifest.readText() == report)
    }
}

class UjiCharactersTest {
    private fun record(session: String, x: Int) =
        "WORD ? $session\nNUMSTROKES 2\nPOINTS 2 # $x 100 $x 200\nPOINTS 1 # $x 300\n"

    @Test fun convertsWriterPartitionsAndRejectsLeakage() {
        val a = record("trn_UJI_W01-01", 100)
        val b = record("tst_UPV_W02-02", 152)
        fun parse(data: String) = UjiCharacters.parse(data.lineSequence())
        val pair = parse("// generated\n$a$b")
        assertEquals(listOf(false, true), pair.map { it.heldOut })
        assertNotEquals(pair.first().session, pair.last().session)
        assertEquals(pair.first().strokes.first().points.x(0), pair.last().strokes.first().points.x(0))
        assertTrue(pair.all { it.strokes.size == 2 && it.label == "?" && it.strokes.last().startMs == 0L })
        for (bad in listOf(b.replace("W02", "W01"), b.replace("152", "100"),
            b.replace("tst", "bad"), b.replace("POINTS 2", "POINTS 3"), b.substringBeforeLast("POINTS")))
            assertFailsWith<IllegalArgumentException> { parse(a + bad) }
    }

    @Test fun completeGeneratedCohortFreezesByWriter() {
        val root = Files.createTempDirectory("uji-generated").toFile()
        try {
            val input = root.resolve("generated.txt")
            input.bufferedWriter().use { out ->
                for (writer in 1..60) {
                    val split = if (writer <= 40) "trn" else "tst"
                    for (letter in 0..96) for (rep in 1..2) {
                        val session = "${split}_UJI_W${writer.toString().padStart(2, '0')}-0$rep"
                        out.write(record(session, writer * 200 + letter * 2 + rep).replace('?', (256 + letter).toChar()))
                    }
                }
            }
            val samples = UjiCharacters.freeze(input, root.resolve("manifest"))
            val tune = samples.filterNot { it.heldOut }.map { it.session }.toSet()
            val held = samples.filter { it.heldOut }.map { it.session }.toSet()
            assertEquals(11640, samples.size)
            assertEquals(40, tune.size)
            assertEquals(20, held.size)
            assertTrue(tune.intersect(held).isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun freezeRejectsChangedInputs() {
        val root = Files.createTempDirectory("uji-check").toFile()
        try {
            val manifest = root.resolve("manifest")
            UjiCharacters.verifyOrCreate(manifest, "first")
            UjiCharacters.verifyOrCreate(manifest, "first")
            assertFailsWith<IllegalArgumentException> { UjiCharacters.verifyOrCreate(manifest, "second") }
            assertEquals("first", manifest.readText())
        } finally { root.deleteRecursively() }
    }
}
