package app.anotelly.core.ui.shell

import app.anotelly.core.ink.*
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Palettes in every tool and the eyedropper's magnifier (docs/features/colour-picker.md). */
class PaletteTest {
    @Test fun aPaletteReachesEveryToolAndIsKept() = runTest {
        val r = panelRig(); val s = r.app.settings; val t = r.editor.tools; val sea = Palettes.ready.single { it.id == "sea" }
        showPanels(r, 1200, 900) {
            r.shell.openSheet(ShellSheetPage.Colour); settle(); click("Basic"); click("Sea"); settle(); assertEquals(sea, s.palette)
            click("Use for this pen"); settle(); assertEquals(sea.colors.take(PenConfig.MAX_COLORS), t.penConfig.colors); assertTrue(s.quickInk(false).colours.all { it in sea.colors })
            r.app.note!!.run!!.invoke(); settle(); assertEquals(BrushCatalog.colors, t.penConfig.colors); r.shell.closeSheet(); settle()
            // Lines, fills and text offer the same colours, and any other.
            for ((tray, what) in listOf("shape" to "Line", "text" to "Text")) { t.tool = if (tray == "shape") Tool.Shape else Tool.Text; settle(); r.shell.popover = tray; settle(); for (c in sea.colors.take(3)) assertTrue(nodes().any { name(it) == "$what ${app.anotelly.core.ui.design.ColorNames.nameOf(c)}" }, "$tray $what"); assertTrue(has("$what: other colour"), tray) }
            r.shell.popover = null; settle()
        }
        // One's own: made, changed, renamed, removed and brought back; all of it is there after a restart.
        assertTrue(s.addPalette("Biology", listOf(1, 2))); assertTrue(s.addPalette("Biology", listOf(3))); assertEquals(listOf("Biology", "Biology 2"), s.palettes.map { it.name })
        val id = s.palettes[0].id; s.changePalette(id, name = "Cells|", colors = listOf(5, 5, 6)); s.choosePalette(id); val back = s.removePalette(id); assertEquals("basic", s.palette.id); back(); assertEquals("Cells", s.palette.name); assertEquals(2, s.palette.colors.size)
        advanceUntilIdle(); val again = AppState(r.store, kotlinx.coroutines.test.StandardTestDispatcher(testScheduler), this, { 1L }); again.settings.load(); advanceUntilIdle(); assertEquals(s.palettes, again.settings.palettes); assertEquals("Cells", again.settings.palette.name)
        coroutineContext.cancelChildren()
    }

    @Test fun theMagnifierShowsWhatIsThereAndTheColourGoesBackToItsTool() = runTest {
        val r = panelRig(); val e = r.editor; val p = r.page; e.viewport.setViewSize(800f, 900f); e.gestures.density = 1f
        val blue = 0xFF1E4FD8.toInt(); val red = 0xFFD32F2F.toInt()
        e.perform(listOf(Operation.PutElement(p, PageElement("box", ElementKind.Shape.id, 100f, 100f, 80f, 60f, color = red, shape = ShapeType.Rectangle.id, strokeW = 4f, fill = blue)), Operation.PutElement(p, PageElement("ring", ElementKind.Shape.id, 100f, 300f, 80f, 60f, color = red, shape = ShapeType.Rectangle.id, strokeW = 4f))))
        fun look(x: Float, y: Float) { e.previewPick(e.viewport.pageToScreenX(0, x), e.viewport.pageToScreenY(0, y)) }
        look(140f, 130f); assertEquals(blue, e.pick!!.color, "the filling")
        look(100f, 130f); assertEquals(red, e.pick!!.color); look(140f, 330f); assertEquals(-1, e.pick!!.color, "an empty shape shows the paper")
        // A see-through filling, a sticker between its pieces and a text box beside its words give what is seen there.
        e.perform(listOf(Operation.PutElement(p, PageElement("pale", ElementKind.Shape.id, 250f, 100f, 80f, 60f, color = red, shape = ShapeType.Rectangle.id, fill = 0x801E4FD8.toInt())), Operation.PutElement(p, PageElement("sun", ElementKind.Sticker.id, 260f, 200f, 60f, 60f, color = red, name = "sun")), Operation.PutElement(p, PageElement("words", ElementKind.Text.id, 250f, 300f, 200f, 40f, color = red, text = "Hello", fontSize = 20f))))
        e.textRowsOf = { el -> TextLines.layout(el) { it.length * 10f } }
        look(290f, 130f); assertEquals(0xFF8EA6EB.toInt(), e.pick!!.color); look(290f, 230f); assertEquals(red, e.pick!!.color); look(262f, 202f); assertEquals(-1, e.pick!!.color); look(270f, 312f); assertEquals(red, e.pick!!.color); look(420f, 312f); assertEquals(-1, e.pick!!.color)
        e.setPagesPaper(listOf(p), 0xFAF3DD, alsoForNewPages = false); look(300f, 500f); assertEquals(0xFFFAF3DD.toInt(), e.pick!!.color)
        for ((tool, now) in listOf<Pair<Tool, () -> Int>>(Tool.Shape to { e.tools.shape.color }, Tool.Sticker to { e.tools.stickerColor }, Tool.Tape to { e.tools.tapeColor }, Tool.Text to { e.tools.textColor })) { e.tools.tool = tool; e.toggleEyedropper(); look(140f, 130f); e.finishPick(); assertEquals(tool, e.tools.tool); assertEquals(blue, now(), "$tool") }
        // A page full of writing does not slow the pointer down.
        e.perform((0 until 1500).map { k -> Operation.AddStroke(p, Stroke("s$k", BrushSpec("ballpoint", red, 1.5f), StrokePoints.Builder().apply { for (i in 0..40) add(20f + k % 10 * 50 + i, 20f + k / 10 * 5f + i % 5, .5f, timeMs = i) }.build())) })
        repeat(20) { look(200f + it, 300f) }; val times = (0 until 40).map { val t0 = System.nanoTime(); look(200f + it, 300f + it); (System.nanoTime() - t0) / 1e6 }.sorted(); assertTrue(times[20] < 12, "${times[20]} ms")
        coroutineContext.cancelChildren()
    }
}
