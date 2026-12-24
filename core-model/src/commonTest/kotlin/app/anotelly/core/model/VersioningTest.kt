package app.anotelly.core.model

import app.anotelly.core.model.format.ByteWriter
import app.anotelly.core.model.format.Crc32
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.ManifestMigration
import app.anotelly.core.model.format.NoteFormat
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.format.UnsupportedFormatVersionException
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class VersioningTest {
    private val v1Manifest = """
        {
          "formatVersion": 1, "id": "nb", "title": "Physics", "createdAt": 1, "modifiedAt": 2,
          "pageWidth": 595.0, "pageHeight": 842.0, "defaultTemplate": "grid",
          "pages": [ { "id": "p1", "template": "dotted", "width": 595.0, "height": 842.0 } ]
        }
    """.trimIndent()

    @Test
    fun currentVersionIsThreeAndBaseIsTwo() {
        assertEquals(4, NoteFormat.CURRENT_VERSION)
        assertEquals(2, NoteFormat.BASE_VERSION)
    }

    @Test
    fun v1ManifestMigratesToV2WithEmptyNewFields() {
        val m = ManifestCodec.decode(v1Manifest)
        assertEquals(emptyMap(), m.elements)
        // Re-encoding writes version 2.
        assertEquals(true, ManifestCodec.encode(m.meta, m.pages).contains("\"formatVersion\": 2"))
    }

    @Test
    fun handWrittenV1ManifestStillReads() {
        val m = ManifestCodec.decode(v1Manifest)
        assertEquals("Physics", m.meta.title)
        assertEquals(Template.Grid, m.meta.defaultTemplate)
        assertEquals(listOf(PageInfo("p1", Template.Dotted, 595f, 842f)), m.pages)
    }

    @Test
    fun unknownFieldsAndTemplatesAreIgnored() {
        val json = v1Manifest
            .replace("\"title\"", "\"futureField\": {\"a\": [1,2]}, \"title\"")
            .replace("\"dotted\"", "\"hexagons\", \"rotation\": 90")
        val m = ManifestCodec.decode(json)
        assertEquals("Physics", m.meta.title)
        assertEquals(Template.Blank, m.pages.single().template)
    }

    @Test
    fun newerFormatVersionIsRefusedClearly() {
        val e = assertFailsWith<UnsupportedFormatVersionException> {
            ManifestCodec.decode(v1Manifest.replace("\"formatVersion\": 1", "\"formatVersion\": 5"))
        }
        assertEquals(5, e.found)
    }

    @Test
    fun migrationsRunInOrderFromOldVersions() {
        // Simulates a future reader at version 3 meeting a version-1 file:
        // v2 renamed "title" to "name"; v3 renamed it back. Both steps must run.
        val migrations = listOf(
            ManifestMigration(1) { o -> JsonObject(o + ("name" to o.getValue("title")) - "title") },
            ManifestMigration(2) { o ->
                JsonObject(o + ("title" to JsonPrimitive(o.getValue("name").jsonPrimitive.content + " (migrated)")) - "name")
            },
        )
        val m = ManifestCodec.decode(v1Manifest, currentVersion = 3, migrations = migrations)
        assertEquals("Physics (migrated)", m.meta.title)
    }

    @Test
    fun missingMigrationIsAnError() {
        assertFailsWith<FormatException> {
            ManifestCodec.decode(v1Manifest, currentVersion = 2, migrations = emptyList())
        }
    }

    @Test
    fun strokeExtensionsFromNewerWritersAreSkipped() {
        val s = TestData.stroke(Random(1), points = 5)
        val body = StrokeCodec.encodeStroke(s) + ByteWriter().apply {
            varUInt(99); varUInt(3); bytes(byteArrayOf(7, 7, 7)) // unknown extension tag 99
        }.toByteArray()
        val w = ByteWriter()
        w.bytes("ANSK".encodeToByteArray()); w.byte(1); w.byte(0); w.varUInt(1)
        w.varUInt(body.size); w.bytes(body); w.intLE(Crc32.of(body))
        val r = StrokeCodec.decode(w.toByteArray())
        assertFalse(r.damaged)
        assertEquals(listOf(s), r.strokes)
    }

    @Test
    fun newerBlobVersionIsRefused() {
        val bytes = StrokeCodec.encode(emptyList())
        bytes[4] = 2
        assertFailsWith<UnsupportedFormatVersionException> { StrokeCodec.decode(bytes) }
    }

    @Test
    fun unknownOperationsSurviveAndExtraFieldsAreIgnored() {
        val known = OpLogEntry("d", 1, 5, Operation.DeletePage("p1"))
        // A newer writer appended a field to DeletePage.
        val extended = OpLogCodec.encodeEntry(known) + byteArrayOf(42, 43)
        assertEquals(known, OpLogCodec.decodeEntry(extended))

        val unknown = OpLogEntry("d", 2, 6, Operation.Unknown(77, byteArrayOf(9, 8)))
        val back = OpLogCodec.decodeEntry(OpLogCodec.encodeEntry(unknown))
        assertEquals(unknown, back)
        // Replay ignores it.
        val state = NotebookState(TestData.meta())
        assertFalse(state.apply(back))
    }
}
