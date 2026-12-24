package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.Ds
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.ai.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the writing screen with made-up notes and a stand-in canvas that draws the real desk, paper, elements and plain
 * ink. Pictures are written only when ANOTELLY_SHOTS is set.
 */
class ShellScreenshots {
    @AfterTest fun back() { DeskTheme.current = DeskTheme.Desk }

    private fun TestScope.shot(r: PanelRig, name: String, w: Int, h: Int, dark: Boolean = false, setUp: () -> Unit = {}, over: @androidx.compose.runtime.Composable () -> Unit = {}) {
        val e = r.editor
        val scene = ImageComposeScene(w, h, Density(1f), Dispatchers.Unconfined) {
            AnotellyTheme(dark = dark, textScale = r.app.settings.textSize, strong = r.app.settings.strongContrast) {
                CompositionLocalProvider(LocalEditorLayers provides e) {
                    NotebookShell(r.app, e, r.platform, Modifier) { m ->
                        val painter = rememberElementPainter(e)
                        val paper = LocalPaperColors.current
                        Canvas(m.onSizeChanged { e.viewport.setViewSize(it.width.toFloat(), it.height.toFloat()) }) {
                            e.version
                            drawDesk(paper)
                            val vp = e.viewport
                            for (i in vp.rowsToDraw(size.height)) {
                                val page = e.pages[i]
                                val l = vp.pageOriginX(i); val t = vp.pageOriginY(i); val s = vp.scale
                                drawSheet(paper.forPage(page), l, t, page.width * s, page.height * s)
                                drawPageBackground(e, painter, page, l, t, s, paper.forPage(page), maxOf(0f, t), minOf(size.height, t + page.height * s))
                                drawPageElements(e, painter, page.id, l, t, s, ElementLayer.Below)
                                withTransform({ translate(l, t); scale(s, s, androidx.compose.ui.geometry.Offset.Zero) }) { for (st in e.drawableStrokes(page.id)) drawModelStroke(st) }
                                drawPageElements(e, painter, page.id, l, t, s, ElementLayer.Above)
                            }
                        }
                    }
                    over()
                }
            }
        }
        try {
            var t = 0L
            fun frames() = repeat(6) { t += 16_000_000L; scene.render(t) }
            frames(); setUp(); repeat(3) { frames(); advanceUntilIdle() }
            val img = scene.render(t + 400_000_000L)
            val out = System.getenv("ANOTELLY_SHOTS")
            if (out.isNullOrBlank()) assertTrue(img.width == w)
            else File(out).apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }

    private fun PanelRig.fill() {
        val p = page
        fun text(id: String, x: Float, y: Float, w: Float, t: String, preset: TextPreset = TextPreset.Body, link: String? = null, list: String? = null, h: Float = 24f) =
            Operation.PutElement(p, preset.on(PageElement(id, ElementKind.Text.id, x, y, w, h, text = t, color = 0xFF1F2328.toInt(), link = link, list = list)))
        val ops = arrayListOf<Operation>(
            text("t", 60f, 50f, 460f, "Photosynthesis", TextPreset.Title, h = 38f),
            text("h", 60f, 110f, 300f, "What a plant needs", TextPreset.Heading, h = 28f),
            text("l", 60f, 146f, 260f, "[x] Light\nWater\nCarbon dioxide", list = Checklist.LIST, h = 60f),
            text("w", 60f, 230f, 300f, "More at www.example.org", link = "https://www.example.org"),
            Operation.PutElement(p, PageElement("s", ElementKind.Shape.id, 360f, 120f, 150f, 90f, color = 0xFF2E7D32.toInt(), shape = ShapeType.RoundRect.id, strokeW = 2.5f, fill = 0x332E7D32, link = "page:${editor.pages[1].id}")),
            Operation.PutElement(p, PageElement("st", ElementKind.Sticker.id, 408f, 136f, 54f, 54f, color = 0xFFF4B400.toInt(), name = "sun")),
        )
        TapePattern.entries.forEachIndexed { i, t -> ops += Operation.PutElement(p, PageElement("tape$i", ElementKind.Tape.id, 60f + (i % 2) * 230f, 280f + (i / 2) * 34f, 210f, 22f, color = TAPE_COLORS[i % TAPE_COLORS.size], name = t.id)) }
        Stickers.all.forEachIndexed { i, s -> ops += Operation.PutElement(p, PageElement("k$i", ElementKind.Sticker.id, 60f + (i % 11) * 44f, 430f + (i / 11) * 44f, 34f, 34f, color = Stickers.colors[i % 5], name = s.name)) }
        fun wave(id: String, y: Float, brush: BrushSpec) = Operation.AddStroke(p, Stroke(id, brush, StrokePoints.Builder().apply { for (i in 0..110) add(60f + i * 4f, y + 6f * kotlin.math.sin(i / 3f), .6f, timeMs = i * 6) }.build()))
        ops += wave("i", 640f, BrushSpec("ballpoint", 0xFF1E4FD8.toInt(), 2f))
        ops += wave("m", 640f, BrushSpec(BrushIds.HIGHLIGHTER, 0xFFFFEB3B.toInt(), 16f))
        editor.perform(ops)
    }

    @Test
    fun theWritingScreenDraws() = runTest {
        val r = panelRig()
        r.fill()
        shot(r, "shell-wide", 1360, 860)
        if (System.getenv("ANOTELLY_SHOTS").isNullOrBlank()) { coroutineContext.cancelChildren(); return@runTest }
        shot(r, "shell-pen", 1360, 860, setUp = { r.shell.popover = "pen" })
        r.app.settings.updateDeskTheme(DeskTheme.Indigo)
        r.editor.setPagesPaper(listOf(r.page), PaperTint.Cream.rgb)
        r.app.settings.updateShelfTools(ShelfTools.default + listOf("tape", "laser"))
        shot(r, "shell-indigo", 1360, 900, setUp = { r.editor.pdfPanel = PdfTab.Outline })
        r.app.settings.updateDeskTheme(DeskTheme.Forest)
        shot(r, "shell-arrange", 1100, 860, dark = true, setUp = { r.editor.pdfPanel = null; r.shell.arrangeOpen = true })
        coroutineContext.cancelChildren()
        val f = panelRig(pointer = "Finger")
        f.fill()
        DeskTheme.current = DeskTheme.Rose
        shot(f, "shell-tablet", 1280, 800)
        shot(f, "shell-phone", 400, 860)
        f.app.settings.updateFloatingBar(true); shot(f, "phone-float", 400, 860); shot(f, "phone-float-side", 860, 400); f.app.settings.updateFloatingBar(false)
        coroutineContext.cancelChildren()
    }

    /** The windows and strips of tables, maths, sound, the scanner, tabs and the side view. */
    @Test
    fun theNewWindowsDraw() = runTest {
        val shots = !System.getenv("ANOTELLY_SHOTS").isNullOrBlank()
        val r = panelRig(); r.fill()
        val t = TableData.empty(4, 4).let { d -> listOf(listOf("Fruit", "Price", "Number", "Total"), listOf("Apples", "2.5", "4", "=B2*C2"), listOf("Pears", "3", "2", "=B3*C3"), listOf("Sum", "", "=SUM(C2:C3)", "=SUM(D2:D3)")).foldIndexed(d) { i, a, row -> row.foldIndexed(a) { j, b, c -> b.with(i, j, c) } } }
        val g = GraphData(listOf(GraphFn("x^2/4 - 2", 0xFF1E4FD8.toInt()), GraphFn("2sin(x)", 0xFFD9480F.toInt())))
        val table = PageElement("tab", ElementKind.Table.id, 60f, 60f, 360f, 110f, text = t.encode(), color = 0xFF2E5BFF.toInt())
        val p2 = r.editor.pages[1].id
        r.editor.perform(listOf(Operation.PutElement(p2, table), Operation.PutElement(p2, PageElement("gr", ElementKind.Graph.id, 60f, 200f, 300f, 220f, text = g.encode()))))
        shot(r, "new-table", 1360, 860, setUp = { r.shell.bench = Bench.Table(p2 to table) })
        if (!shots) { coroutineContext.cancelChildren(); return@runTest }
        r.shell.bench = null
        shot(r, "new-maths", 1100, 860, setUp = { r.shell.bench = Bench.Maths("x^2 - 5x + 6 = 0") })
        shot(r, "new-graph", 1100, 860, dark = true, setUp = { r.shell.bench = Bench.Graph(p2 to r.editor.state.element(p2, "gr")!!) })
        r.shell.bench = null
        r.editor.viewport.scrollToPage(1)
        r.store.createNotebook("Physics", pageCount = 3); val other = r.store.createNotebook("A very long title for the history notebook", pageCount = 2)
        r.app.books.opened(other, "A very long title for the history notebook"); r.app.books.opened("x", "Physics")
        r.app.books.openSide(other); advanceUntilIdle()
        shot(r, "new-split", 1360, 860, setUp = { r.editor.viewport.scrollToPage(1) })
        shot(r, "new-split-phone", 420, 860)
        r.app.books.closeSide(); advanceUntilIdle()
        shot(r, "new-pick", 900, 760, setUp = { r.app.books.picking = OpenBooks.Pick.Side }); r.app.books.picking = null
        // Sound, with a made-up microphone.
        var heard = 0
        r.app.sound.devices = object : SoundDevices {
            override fun microphone(): SoundIn = object : SoundIn { override fun read(into: ShortArray): Int { if (heard > 40 * 20) return 0; heard++; for (k in into.indices) into[k] = (12000 * kotlin.math.sin(k * .2) * kotlin.math.abs(kotlin.math.sin(heard / 25.0))).toInt().toShort(); return into.size }; override fun close() {} }
            override fun speaker(): SoundOut = object : SoundOut { var n = 0; override fun write(pcm: ShortArray, n: Int) { if (this.n++ > 60) Thread.sleep(200) }; override fun close(drain: Boolean) {} }
        }
        fun until(done: () -> Boolean) = repeat(2000) { if (!done()) { advanceUntilIdle(); Thread.sleep(3) } }
        r.app.sound.record(); until { r.app.sound.positionMs >= 40_000 }
        shot(r, "new-recording", 1100, 760); r.app.sound.mark("Definition"); r.app.sound.stop(); until { r.app.sound.mode == SoundState.Mode.Off }
        r.app.sound.play(r.app.sound.recordings(r.editor)[0].id); until { r.app.sound.positionMs > 2000 }
        shot(r, "new-playing-phone", 400, 860, dark = true); shot(r, "new-recordings", 1100, 760, setUp = { r.app.sound.listOpen = true }); r.app.sound.listOpen = false; r.app.sound.stop(); advanceUntilIdle()
        // The scanner with a drawn photo.
        fun png(p: Pixels): PickedImage { val b = java.awt.image.BufferedImage(p.width, p.height, 2); b.setRGB(0, 0, p.width, p.height, p.data, 0, p.width); return PickedImage(java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(b, "png", it) }.toByteArray(), "image/png", p.width, p.height) }
        r.app.capture.encode = { p, _, _ -> png(p) }; r.app.capture.camera = {}
        val img = java.awt.image.BufferedImage(900, 1200, 2).also { b -> b.createGraphics().run { color = java.awt.Color(120, 86, 60); fillRect(0, 0, 900, 1200); color = java.awt.Color(232, 230, 220); fill(java.awt.Polygon(intArrayOf(150, 790, 840, 70), intArrayOf(120, 90, 1090, 1040), 4)); color = java.awt.Color(40, 40, 60); font = java.awt.Font("SansSerif", 0, 40); rotate(-.03); drawString("Homework, page 1", 200, 260); font = font.deriveFont(26f); for (i in 0..14) drawString("The quick brown fox jumps over the lazy", 200, 330 + i * 44); dispose() } }
        val photo = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray().let { PickedImage(it, "image/png", 900, 1200) }
        val job = ScanJob(r.app.capture); shot(r, "new-scan-empty", 900, 760, setUp = { r.shell.bench = Bench.Scan(job) }); r.shell.bench = null
        job.add(listOf(photo, photo)); repeat(400) { if (job.sheets.any { it.found == null }) { advanceUntilIdle(); Thread.sleep(5) } }
        for (s in job.sheets) s.thumb = decodeImage(job.develop(s, 900, true).bytes)
        shot(r, "new-scan", 1100, 900, setUp = { r.shell.bench = Bench.Scan(job); repeat(60) { advanceUntilIdle(); Thread.sleep(10) } }); r.shell.bench = null
        shot(r, "new-scan-phone", 400, 860, setUp = { r.shell.bench = Bench.Scan(job); repeat(60) { advanceUntilIdle(); Thread.sleep(10) } }); r.shell.bench = null
        coroutineContext.cancelChildren()
    }

    /** Lines of real handwriting (ANOTELLY_INK: a benchmark file) as they look while they are being beautified. */
    @Test
    fun reviewDeckAndHeadingDraw() = runTest {
        val r = panelRig(recognizer = FakeReader()); r.fill(); val e = r.editor; val p = r.page
        fun side(y: Float) = CardSide(p, 30f, y, 330f, 120f)
        e.perform((0..6).map { app.anotelly.core.model.oplog.Operation.PutCard(Flashcard("c$it", side(30f + it * 40), side(170f + it * 40), createdAt = 1, lapses = it % 3, reviews = it)) })
        e.cardsOpen = true; shot(r, "review-deck", 1200, 820)
        for ((n, w, h) in listOf(Triple("review-full", 1200, 820), Triple("review-phone", 400, 860))) { r.shell.review = ReviewSession(listOf("c0", "c1", "c2")).also { it.index = 1; it.showBack = true }; shot(r, n, w, h, dark = w < 500) }
        r.shell.review = null; e.cardsOpen = false
        e.tools.tool = Tool.Lasso; e.selectAll(p); shot(r, "heading-panel", 1200, 820, setUp = { r.shell.barPanel = "heading" })
        r.shell.barPanel = null; e.selection = null; e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, e.state.element(p, "w")!!.copy(text = "Light is caught by chlorophyll in the leaf", link = null, w = 420f, spans = listOf(TextSpan(0, 5, bold = true), TextSpan(19, 30, color = 0xFF2E7D32.toInt(), bold = true), TextSpan(38, 42, link = "page:" + e.pages[1].id))))))
        shot(r, "words-page", 1200, 820); e.textDraft = TextDraft(p, e.state.element(p, "w")!!, isNew = false); shot(r, "words-edit", 1200, 820, setUp = {})
        coroutineContext.cancelChildren()
    }

    @Test
    fun theLargestWordsAndStrongColoursDraw() = runTest {
        for ((n, w, h) in listOf(Triple("large-pen", 1200, 860), Triple("large-phone", 400, 860), Triple("large-colour", 1200, 860))) {
            val r = panelRig(pointer = if (w < 500) "Finger" else "Mouse"); r.fill(); r.app.settings.updateTextSize(1.5f); r.app.settings.updateContrast(true)
            when (n) { "large-pen" -> shot(r, n, w, h, setUp = { r.shell.popover = "pen" }); "large-phone" -> { r.editor.tools.tool = Tool.Lasso; r.editor.selectAll(r.page); shot(r, n, w, h, dark = true, setUp = { r.shell.barPanel = "more" }) }; else -> shot(r, n, w, h, setUp = { r.shell.openSheet(ShellSheetPage.Colour) }) }
        }
        DeskTheme.strong = false; coroutineContext.cancelChildren()
    }

    /** The screens people see most, as they are used in the app: for looking at them all at once. */
    @Test
    fun theMainPlacesDraw() = runTest {
        val r = panelRig(); r.fill(); val app = r.app; val e = r.editor; app.settings.updateFloatingBar(true)
        app.web.browser = { _, _ -> }; app.atlas.view = { _, _ -> }; app.sound.devices = object : SoundDevices { override fun microphone(): SoundIn = error(""); override fun speaker(): SoundOut = error("") }
        app.ai.net = object : app.anotelly.core.storage.LineHttp { override suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit) {} }
        shot(r, "main-write", 1360, 860); for ((p, tool) in listOf("pen" to Tool.Pen, "eraser" to Tool.Eraser, "insert" to Tool.Pen, "moreTools" to Tool.Bucket, "text" to Tool.Text, "shape" to Tool.Shape, "lasso" to Tool.Lasso)) { e.tools.tool = tool; shot(r, "main-$p", 1360, 860, setUp = { app.shell.popover = p }); app.shell.popover = null }
        app.shell.popover = null; e.tools.tool = Tool.Pen; shot(r, "main-more", 1360, 860, setUp = { app.shell.openMore() }); app.shell.closeMenus()
        e.cardsOpen = true; shot(r, "main-study", 1360, 860); e.cardsOpen = false
        e.tools.tool = Tool.Lasso; e.selectAll(r.page); shot(r, "main-select", 1360, 860); shot(r, "main-select-more", 1360, 860, setUp = { app.shell.barPanel = "more" }); shot(r, "main-turn", 1360, 860, setUp = { app.shell.barPanel = "transform" })
        coroutineContext.cancelChildren()
    }

    @Test
    fun tabsAndBarsDraw() = runTest {
        for ((n, w, h) in listOf(Triple("tabs", 1360, 900), Triple("tabs-phone", 400, 860), Triple("tabs-zoomed", 1360, 900))) {
            val r = panelRig(pointer = if (w < 500) "Finger" else "Mouse"); r.fill(); val e = r.editor; r.app.settings.updateFloatingBar(n != "tabs-zoomed"); for ((k, t) in listOf("Biology", "Chemistry lab", "History", "Organic reactions").withIndex()) r.app.books.opened("t$k", t); r.app.books.move(0, 1)
            r.app.settings.updateShelfTools(ShelfTools.default + listOf("pen:ink.ballpoint", "pen:pencil", "pen:marker", "pen:brush"))
            if (w < 500) { e.tools.tool = Tool.Lasso; e.selectAll(r.page) }
            shot(r, n, w, h, dark = n == "tabs-zoomed", setUp = { if (n == "tabs-zoomed") e.viewport.zoomTo(1.6f, animated = false) })
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun coloursDraw() = runTest {
        val r = panelRig(); r.fill(); val e = r.editor; r.app.settings.addPalette("Biology", app.anotelly.core.ink.Palettes.ready[5].colors)
        shot(r, "colour-sheet", 1200, 900, setUp = { r.shell.openSheet(ShellSheetPage.Colour) }); r.shell.closeSheet()
        e.tools.tool = Tool.Shape; shot(r, "colour-shape", 1200, 900, setUp = { r.shell.popover = "shape" }); shot(r, "colour-phone", 400, 860, dark = true, setUp = { r.shell.popover = "shape" }); r.shell.popover = null
        e.tools.tool = Tool.Eyedropper
        for ((n, w) in listOf("loupe" to 1200, "loupe-phone" to 400)) shot(r, n, w, 820, over = { PageToolLayer(e, false, { false }) }, setUp = { e.previewPick(e.viewport.pageToScreenX(0, 418f), e.viewport.pageToScreenY(0, 172f)) })
        coroutineContext.cancelChildren()
    }

    @Test
    fun beautifyWhileWritingDraws() = runTest {
        val file = System.getenv("ANOTELLY_INK")?.takeIf { it.isNotBlank() } ?: return@runTest
        for ((k, font) in listOf(BeautifyFont.PatrickHand, BeautifyFont.DancingScript, BeautifyFont.Nunito).withIndex()) {
            val r = panelRig(pages = 1); val e = r.editor; val app = r.app
            app.handwriting.update(app.handwriting.config.copy(language = "en-US", live = true, font = font, liveCare = LiveCare.Normal)); e.live = LiveBeautify(app, e, Dispatchers.Unconfined)
            var y = 0f; var at = 1L; val said = ArrayList<String>()
            for (line in File(file).readLines().filter { it.isNotBlank() }) {
                val (id, _, ink) = line.split('\t')
                val strokes = ink.split(';').mapIndexed { i, s -> val b = StrokePoints.Builder(); for (p in s.split(' ')) { val v = p.split(','); b.add(v[0].toFloat(), v[1].toFloat() - 50f + y, .5f, timeMs = v[2].toInt()) }; at += 300; Stroke("$id$i", BrushSpec("ballpoint", 0xFF1E3A8A.toInt(), 1.5f), b.build(), startMs = at) }
                for (s in strokes) { e.addStroke(r.page, s); repeat(2) { testScheduler.runCurrent(); Thread.sleep(1) } }
                // The last line is still being written.
                if (line != File(file).readLines().last { it.isNotBlank() }) repeat(40) { testScheduler.advanceTimeBy(100); testScheduler.runCurrent(); Thread.sleep(12) } else repeat(60) { testScheduler.runCurrent(); Thread.sleep(12) }
                y += 46f
            }
            println("live $font: " + e.elements(r.page).filter { it.type == ElementKind.InkText }.joinToString(" ") { it.text.orEmpty() })
            shot(r, "live-$k", 1200, 860, setUp = { e.viewport.scrollToPage(0); if (k == 0) r.shell.liveOpen = true })
            r.shell.liveOpen = false; coroutineContext.cancelChildren()
        }
    }

    @Test
    fun readerChoiceDraws() = runTest {
        val r = panelRig(pages = 1); r.app.handwriting.update(r.app.handwriting.config.copy(language = "en-US", live = true))
        for (dark in listOf(false, true)) shot(r, if (dark) "reader-dark" else "reader", 900, 700, dark, over = {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                androidx.compose.foundation.layout.Column(Modifier.background(Ds.colors.surfaceRaised).padding(20.dp).width(400.dp), Arrangement.spacedBy(8.dp)) { LiveOptions(r.app); ReaderChoice(r.app); HandChoice(r.app) }
            }
        })
        shot(r, "teach", 900, 700, over = { TeachHand(r.app) {} })
        coroutineContext.cancelChildren()
    }

    @Test
    fun floatingBarsWebAndAiDraw() = runTest {
        val r = panelRig(pages = 3); r.fill(); val app = r.app; app.settings.updateFloatingBar(true)
        app.ai.net = object : app.anotelly.core.storage.LineHttp { override suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit) {} }
        app.ai.box = object : app.anotelly.core.storage.SecretBox { override fun seal(data: ByteArray) = data; override fun open(data: ByteArray) = data }
        app.handwriting.update(app.handwriting.config.copy(live = true)); r.editor.live = LiveBeautify(app, r.editor)
        shot(r, "float-wide", 1700, 900); shot(r, "float-dark", 1366, 768, dark = true, setUp = { r.shell.popover = "pen" }); r.shell.popover = null
        shot(r, "float-phone", 420, 860)
        shot(r, "web", 1366, 900, setUp = { r.shell.webOpen = true }); r.shell.webOpen = false
        shot(r, "ai-welcome", 1366, 900, setUp = { r.shell.aiOpen = true })
        app.ai.updateKey("demo"); app.ai.lines += AiLine(true, "Explain simply", "Page 1"); app.ai.lines += AiLine(false, "A cell is like a small town.\n- The nucleus is the town hall: it keeps the plans.\n- The mitochondria are the power station.\n\nThe membrane is the town wall: it decides what comes in.")
        shot(r, "ai-talk", 1366, 900)
        app.ai.game = QuizGame(listOf(QuizQuestion("Which part of the cell makes energy?", listOf("Nucleus", "Mitochondria", "Membrane", "Ribosome"), 1, "Mitochondria turn sugar into ATP."))).also { it.pick(0) }
        shot(r, "ai-quiz", 1366, 900, dark = true); r.shell.aiOpen = false; coroutineContext.cancelChildren()
    }
}
