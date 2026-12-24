package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContentToolsTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    @Test
    fun textStickersAndImagesArePlacedEditedAndSaved() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Lined)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val p = e.pages[0].id
        fun tap(tool: Tool, x: Float, y: Float) = e.onPageTool(tool, p, Rect(x, y, x, y), tap = true, x, y)

        tap(Tool.Text, 50f, 80f)
        val draft = assertNotNull(e.textDraft)
        assertTrue(draft.isNew)
        e.saveText(draft, "Hello", 18f, -16777216, 22f)
        val text = e.elements(p).single()
        assertEquals("Hello", text.text)
        assertEquals(18f, text.fontSize)

        tap(Tool.Text, 60f, 90f) // on the box: edit it
        val edit = assertNotNull(e.textDraft)
        assertEquals(text.id, edit.element.id)
        e.saveText(edit, "", 18f, -16777216, 0f) // empty text deletes
        assertEquals(0, e.elements(p).size)

        e.tools.stickerName = "heart"
        tap(Tool.Sticker, 200f, 200f)
        val sticker = e.elements(p).single()
        assertEquals(ElementKind.Sticker, sticker.type)
        assertEquals("heart", sticker.name)
        assertEquals(200f, sticker.centerX, 1e-3f)

        val png = byteArrayOf(9, 8, 7)
        var picked: ((PickedImage) -> Unit)? = null
        e.imagePicker = { picked = it }
        tap(Tool.Image, 300f, 400f)
        picked!!(PickedImage(png, "image/png", 400, 200))
        val image = e.elements(p).last()
        assertEquals(ElementKind.Image, image.type)
        assertEquals(240f, image.w); assertEquals(120f, image.h)
        assertContentEquals(png, e.state.asset(image.assetId!!)!!.bytes)

        e.undo() // the image
        assertNull(e.elements(p).firstOrNull { it.type == ElementKind.Image })
        e.redo()
        e.session.close()
        val saved = store.load(id).state
        assertEquals(e.elements(p), saved.elements(p))
        assertContentEquals(png, saved.asset(image.assetId!!)!!.bytes)
    }

    @Test
    fun stickerFillsTheDraggedBoxAndATapPlacesASmallOne() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Blank)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val p = e.pages[0].id

        e.onPageTool(Tool.Sticker, p, Rect(100f, 120f, 160f, 150f), tap = false, 160f, 150f)
        val dragged = e.elements(p).single()
        assertEquals(100f, dragged.x); assertEquals(120f, dragged.y)
        assertEquals(60f, dragged.w); assertEquals(30f, dragged.h)

        e.onPageTool(Tool.Sticker, p, Rect(300f, 300f, 300f, 300f), tap = true, 300f, 300f)
        val tapped = e.elements(p).last()
        assertEquals(STICKER_TAP_DP, tapped.w); assertEquals(STICKER_TAP_DP, tapped.h)
        assertEquals(300f, tapped.centerX, 1e-3f); assertEquals(300f, tapped.centerY, 1e-3f)

        // Resize afterwards with the lasso: select it and scale it 2x about its top-left.
        e.selectInLasso(p, floatArrayOf(280f, 280f, 320f, 280f, 320f, 320f, 280f, 320f))
        assertEquals(setOf(tapped.id), e.selection!!.elementIds)
        e.transformSelection(app.anotelly.core.model.Affine.scale(2f, tapped.x, tapped.y))
        val bigger = e.elements(p).last()
        assertEquals(STICKER_TAP_DP * 2, bigger.w, 1e-3f)
    }
}
