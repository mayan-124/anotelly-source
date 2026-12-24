package app.anotelly.windows

import app.anotelly.core.model.*
import app.anotelly.core.model.format.*
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.windows.app.SelfTestSteps
import java.io.File
import java.util.zip.*
import kotlin.test.*

class PictureCompatibilityTest {
    @Test fun editedArchiveForLegacyReader() {
        val original = NotebookArchive.read(File("src/test/resources/pictures/v4.anote").inputStream())
        val state = original.state
        val elements = state.elements("p").map { if (it.kind == "image") it.copy(sourceAssetId="a",locked=true,
            alt="Example",edit=PictureEdit(turns=1)) else it }
        val out = File("build/edited.anote")
        ZipOutputStream(out.outputStream()).use { z ->
            fun entry(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            entry("manifest.json",ManifestCodec.encode(state.meta,state.pages,{ elements },assets=state.assets.values,
                formatVersion=NoteFormat.versionFor(state)).encodeToByteArray())
            entry("pages/p.strokes",StrokeCodec.encode(state.strokes("p")))
            entry("assets/a",state.asset("a")!!.bytes)
            entry("oplog.bin",app.anotelly.core.model.oplog.OpLogCodec.encodeLog(emptyList()))
            entry("background.pdf",original.pdf!!)
        }
        val result = NotebookArchive.read(out.inputStream()).state
        assertEquals(state.strokes("p"),result.strokes("p"))
        assertEquals(elements,result.elements("p"))
    }

    @Test fun legacyFiles() {
        for (v in 2..4) {
            val stroke = Stroke("ink", BrushSpec(if (v == 3) BrushIds.STAMP_ROUND else BrushIds.PEN, -1, 2f),
                StrokePoints.Builder().add(1f, 2f, .5f).add(10f, 20f, 1f).build())
            val picture = PageElement("photo", "image", 5f, 6f, 20f, 20f, assetId = "a")
            val elements = if (v == 4) listOf(picture, picture.copy(id = "word", kind = "inktext", text = "Test", assetId = null)) else listOf(picture)
            val file = File("src/test/resources/pictures/v$v.anote")
            val book = NotebookArchive.read(file.inputStream())
            assertEquals(listOf(stroke), book.state.strokes("p"))
            assertEquals(elements, book.state.elements("p"))
            assertNotNull(book.pdf)
            assertEquals(v, NoteFormat.versionFor(book.state))
        }
    }
}
