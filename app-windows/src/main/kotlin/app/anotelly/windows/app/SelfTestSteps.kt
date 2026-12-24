package app.anotelly.windows.app

import app.anotelly.core.ink.SnapShape
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.ink.StampConfig
import app.anotelly.core.ui.shell.toggleAtlas
import app.anotelly.core.ui.shell.ShellSheetPage
import app.anotelly.windows.canvas.StampStats
import app.anotelly.windows.debug.DebugStats
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Stickers
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.TAPE_COLORS
import app.anotelly.core.ui.TAPE_FIRST_HINT
import app.anotelly.core.ui.allTapes
import app.anotelly.core.ui.addPage
import app.anotelly.core.model.oplog.Operation as TapeOp
import app.anotelly.core.model.PageElement as TapeElement
import app.anotelly.core.ui.deleteTape
import app.anotelly.core.ui.recolorTape
import app.anotelly.core.ui.removeAllTape
import app.anotelly.core.ui.resizeTape
import app.anotelly.core.ui.setTapeLifted
import app.anotelly.core.ui.tapeWidth
import app.anotelly.core.ui.tapeWidthStep
import app.anotelly.core.ui.deleteSelection
import app.anotelly.core.ui.selectInLasso
import app.anotelly.core.ui.transformSelection
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.insertBlankPage
import app.anotelly.core.ui.setPagesSize
import app.anotelly.core.ui.EraserMode
import app.anotelly.core.ui.EraserConfig
import app.anotelly.core.ink.EraserFilter
import app.anotelly.core.model.Affine
import app.anotelly.core.ui.selectionBounds
import app.anotelly.core.ui.ExportFormat
import app.anotelly.core.ui.Screen
import app.anotelly.windows.input.AwtPenHost
import app.anotelly.windows.pdf.PdfFiles
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import app.anotelly.core.ui.PdfTab
import app.anotelly.core.ui.LiveCare
import app.anotelly.core.ui.ai.AiScope
import app.anotelly.core.ui.ai.AiService
import app.anotelly.core.ui.BeautifyFont
import app.anotelly.core.ui.isBookmarked
import javax.imageio.ImageIO
import kotlin.math.abs

/** The self-test steps after the core ones: PDF, export, backup, an Android-made notebook. */
class SelfTestSteps(private val app: AppState, private val files: AppFiles, private val actions: WindowsActions) {
    fun all(): List<Pair<String, AppSelfTest.() -> Unit>> = listOf(
        "pen after window changes (maximise, minimise, restore)" to { windowChanges() },
        "PDF import and annotation" to { pdf() },
        "export: PDF, PNG, notebook file" to { export() },
        "backup and restore" to { backup() },
        "Android-made notebook" to { androidMade() },
        "settings" to { settings() },
        "batch B: lasso, tape, sticker, beautify with the pen and the mouse" to { batchB() },
        "beautify while writing: the pen writes a real line and each word changes" to { beautifyLive() },
        "panels inside the window, without mouse or pen: a website and an AI answer from this PC" to { panelsInside() },
        "floating bars, web panel and AI helper: keys, the pen stays off them, an answer from a server on this PC" to { barsAndAi() },
        "sticker size: dragged boxes with the mouse and the pen at three zoom levels" to { stickerSize() },
        "pen settings: panel, shortcuts, per-pen settings on strokes" to { penSettings() },
        "laser: pen and mouse, fades, never saved or undone" to { laser() },
        "recall tape: place and remove tape in every way, with undo and redo" to { recallTape() },
        "depth: eraser, width and colour shortcuts, eyedropper with the mouse and the pen" to { depthTools() },
        "history: Ctrl+Z, Ctrl+Y, Ctrl+Shift+Z, Ctrl+H panel, history kept after reopening" to { history() },
        "pages and zoom: shortcuts, fit page, pages grid, page size, remembered zoom" to { pagesAndZoom() },
        "keys: Ctrl+F, F3, Ctrl+B, Ctrl+Shift+M, zoom and page keys, S / N / O tool keys" to { newKeys() },
        "stamp brushes: each brush with the synthetic pen and the mouse, zoom" to { stampBrushes() },
        "stamp latency: per-frame cost and app-side latency on the real canvas" to { stampLatency() },
    )

    /** Drives the app from inside, so it also runs when Windows takes no made-up input. */
    private fun AppSelfTest.panelsInside() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Panels", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook }); Thread.sleep(1200)
        val e = onEdt { app.editor!! }; onEdt { app.settings.updateFloatingBar(true) }; Thread.sleep(600)
        check("the first page starts below the bars", onEdt { e.viewport.topCover > 20f && e.viewport.pageOriginY(0) >= e.viewport.topCover - 1f }, onEdt { "cover ${e.viewport.topCover} page ${e.viewport.pageOriginY(0)}" })
        val s = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0); s.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        s.createContext("/page") { x -> val b = "<title>Cells</title><body style='font:20px sans-serif;background:#eef6ff;padding:24px'><h1>Plant cells</h1><p>A page from this PC, inside Anotelly.</p>".encodeToByteArray(); x.responseHeaders.add("Content-Type", "text/html"); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
        s.createContext("/v1/chat/completions") { x -> x.requestBody.readBytes(); x.sendResponseHeaders(200, 0); x.responseBody.use { o -> for (w in listOf("Plants ", "make ", "sugar.")) { o.write("data: {\"choices\":[{\"delta\":{\"content\":\"$w\"}}]}\n\n".encodeToByteArray()); o.flush(); Thread.sleep(60) }; o.write("data: [DONE]\n\n".encodeToByteArray()) } }
        s.start(); val at = "http://127.0.0.1:${s.address.port}"
        try {
            check("the browser inside the app is there", onEdt { app.web.browser != null })
            onEdt { app.shell.webOpen = true; app.web.open("$at/page") }
            check("the website opens in the panel", waitFor("page", 15_000) { app.web.page.title == "Cells" && !app.web.page.loading }, onEdt { "'${app.web.page.title}' ${app.web.page.url}" }); Thread.sleep(700); shot("17-web-inside")
            onEdt { app.web.home() }; Thread.sleep(400); check("quick access comes back", onEdt { app.web.page.url == null && app.shell.webOpen }); onEdt { app.web.open("$at/page") }; check("and the site again", waitFor("again", 15_000) { app.web.page.title == "Cells" && !app.web.page.loading })
            onEdt { app.shell.webOpen = false }; Thread.sleep(400); check("closing leaves the page", onEdt { !app.shell.webOpen && app.editor === e })
            onEdt { app.toggleAtlas() }; check("the 3D atlas opens", waitFor("atlas", 20_000) { app.atlas.ready || app.atlas.failed } && !onEdt { app.atlas.failed }); Thread.sleep(2500); shot("19-atlas-inside")
            onEdt { app.atlas.ask(find = "left ventricle") }; Thread.sleep(3500); shot("20-atlas-found"); onEdt { app.atlas.run!!("__atlas.act('photo')") }
            check("its picture is on the page", waitFor("picture") { e.state.elements(e.pages[0].id).any { it.link?.startsWith("model:") == true } }); onEdt { app.toggleAtlas() }; Thread.sleep(500); check("closing the atlas leaves the page", onEdt { !app.atlas.ready && app.editor === e }); shot("21-atlas-picture")
            onEdt { app.ai.use(AiService.Ollama); app.ai.updateAddress("$at/v1"); app.ai.updateModel("self-test"); app.ai.scope = AiScope.Nothing; app.shell.aiOpen = true }; Thread.sleep(500); onEdt { app.ai.ask(e, "What do plants make?") }
            check("the AI's answer comes in", waitFor("answer") { !app.ai.busy && app.ai.trouble == null && app.ai.lines.lastOrNull()?.text == "Plants make sugar." }, onEdt { app.ai.trouble ?: app.ai.lines.lastOrNull()?.text.orEmpty() }); Thread.sleep(300); shot("18-ai-inside")
            onEdt { app.shell.aiOpen = false; app.shell.webOpen = true; app.web.open("$at/page") }; Thread.sleep(1200)
        } finally { onEdt { app.ai.clear(); app.ai.use(AiService.Claude); app.web.clearHistory() } }
        // The notebook closes with a website open: nothing may hang or stay behind.
        val t = System.nanoTime(); onEdt { app.closeNotebook() }; check("closing with a website open is quick", waitFor("library") { app.screen == Screen.Library } && (System.nanoTime() - t) / 1e9 < 3, "${(System.nanoTime() - t) / 1_000_000} ms"); s.stop(0)
    }

    /** The two floating bars and the panels they open. The "AI" is a tiny server of our own on this PC: nothing leaves it. */
    private fun AppSelfTest.barsAndAi() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Bars", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook }); Thread.sleep(900)
        val e = onEdt { app.editor!! }; val was = onEdt { app.settings.floatingBar }; onEdt { app.settings.updateFloatingBar(true); e.tools.tool = Tool.Pen }; Thread.sleep(500)
        check("the first page starts below the bars", onEdt { e.viewport.topCover > 20f && e.viewport.pageOriginY(0) >= e.viewport.topCover - 1f })
        val (bx, by) = onEdt { canvasToScreen(120f, e.viewport.topCover / 2) }; val n = strokeCount()
        injectPenPath(listOf(bx to by, bx + 60 to by)); Thread.sleep(300); check("the pen does not write through a bar", strokeCount() == n, "$n -> ${strokeCount()}")
        onEdt { if (app.screen == Screen.Library) error("the bar was not meant to be pressed"); app.shell.closeMenus(); app.shell.popover = null; e.pagesOpen = false; e.tools.tool = Tool.Pen }
        key(java.awt.event.KeyEvent.VK_F4); check("F4 opens the web panel", waitFor("web") { app.shell.webOpen }); shot("15-web")
        key(java.awt.event.KeyEvent.VK_F4); check("F4 closes it", waitFor("web closed") { !app.shell.webOpen })
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0); var asked = ""
        server.createContext("/v1/chat/completions") { x ->
            asked = x.requestBody.readBytes().decodeToString(); x.responseHeaders.add("Content-Type", "text/event-stream"); x.sendResponseHeaders(200, 0)
            x.responseBody.use { o -> for (w in listOf("Plants ", "make ", "sugar.")) { o.write("data: {\"choices\":[{\"delta\":{\"content\":\"$w\"}}]}\n\n".encodeToByteArray()); o.flush(); Thread.sleep(60) }; o.write("data: [DONE]\n\n".encodeToByteArray()) }
        }
        server.start()
        try {
            onEdt { app.ai.use(AiService.Ollama); app.ai.updateAddress("http://127.0.0.1:${server.address.port}/v1"); app.ai.updateModel("self-test"); app.ai.scope = AiScope.Nothing }
            key(java.awt.event.KeyEvent.VK_F6); check("F6 opens the AI helper", waitFor("ai") { app.shell.aiOpen }); Thread.sleep(400)
            onEdt { app.ai.ask(e, "What do plants make?") }
            check("the answer comes in", waitFor("answer") { !app.ai.busy && app.ai.lines.lastOrNull()?.text == "Plants make sugar." }, onEdt { app.ai.trouble ?: app.ai.lines.lastOrNull()?.text.orEmpty() }); check("the question was sent", "What do plants make?" in asked); shot("16-ai")
            check("a key is sealed by Windows and opens again", onEdt { app.ai.updateKey("self-test-key"); app.ai.hasKey() }); onEdt { app.ai.updateKey(""); app.ai.clear(); app.ai.use(AiService.Claude) }
            key(java.awt.event.KeyEvent.VK_F6); check("F6 closes it", waitFor("ai closed") { !app.shell.aiOpen })
        } finally { server.stop(0) }
        onEdt { app.settings.updateFloatingBar(was); app.closeNotebook() }
    }

    /** The synthetic pen writes a line of somebody's real handwriting; every word must change while the next one is written. */
    private fun AppSelfTest.beautifyLive() {
        val file = System.getenv("ANOTELLY_FIXTURES")?.let { File(it, "written-line.txt") }?.takeIf { it.isFile } ?: run { log("no fixtures: skipped"); return }
        val (said, ink) = file.readLines(); val before = onEdt { app.handwriting.config }
        waitFor("library") { app.screen == Screen.Library }
        onEdt {
            app.handwriting.update(before.copy(language = "en-US", live = true, liveCare = LiveCare.Normal, liveWait = 800, font = BeautifyFont.PatrickHand, dictionary = emptyList()))
            app.library.createNotebook("Beautify live", Template.Blank, PageSize.A4)
        }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook }); Thread.sleep(900)
        val e = onEdt { app.editor!! }; onEdt { e.tools.tool = Tool.Pen }
        fun words() = onEdt { e.elements(e.pages[0].id).filter { it.type == ElementKind.InkText }.sortedBy { it.x } }
        var early = 0; val strokes = ink.split(';')
        for ((i, s) in strokes.withIndex()) {
            val points = s.split(' ').map { p -> val v = p.split(','); onEdt { canvasToScreen(e.viewport.pageToScreenX(0, v[0].toFloat()), e.viewport.pageToScreenY(0, v[1].toFloat())) } }
            injectPenPath(points); Thread.sleep(60)
            if (i == strokes.size - 4) early = words().size
        }
        check("words change while the pen writes on", early >= 3, "$early words before the last strokes")
        waitFor("the last word", 12_000) { e.elements(e.pages[0].id).flatMap { it.strokeIds.orEmpty() }.size == e.strokes(e.pages[0].id).size }
        val now = words(); val text = now.joinToString(" ") { it.text.orEmpty() }; val want = said.lowercase().split(' ')
        shot("14-beautify-live")
        check("the words are right", now.count { it.text.orEmpty().lowercase() in want } >= want.size - 1 && now.size in want.size - 2..want.size, "'$text' for '$said'")
        val last = onEdt { e.elements(e.pages[0].id).last { it.type == ElementKind.InkText } }
        onEdt { e.undo() }
        check("Undo brings the ink back", onEdt { e.elements(e.pages[0].id).none { it.id == last.id } && last.strokeIds.orEmpty().all { id -> e.strokes(e.pages[0].id).any { it.id == id } } })
        key(java.awt.event.KeyEvent.VK_F7); check("F7 switches it off", waitFor("off") { !app.handwriting.config.live })
        onEdt { app.handwriting.update(before); app.closeNotebook() }
    }

    /**
     * Measures the live stroke on the real canvas: each brush and the vector pen draw the same
     * synthetic-pen path (samples about 4 ms apart) at 100 % and 250 %, plus a 6 s chalk
     * scribble. Writes selftest-stamp-latency.txt (docs/latency.md).
     */
    private fun AppSelfTest.stampLatency() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Latency", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val report = StringBuilder()
        fun fmt(l: DebugStats.Latency?) = if (l == null) "–" else "%.2f / %.2f".format(l.p50, l.p95)
        fun pass(label: String, id: String, samples: List<AppSelfTest.PenSample>) {
            onEdt { e.tools.selectPen(id) }
            Thread.sleep(300)
            StampStats.reset()
            pen.stats.resetLatency()
            injectPenSamples(samples, stepMs = 4)
            Thread.sleep(500)
            val lat = pen.stats.snapshot().latency
            val s = StampStats
            val line = "| $label | $id | ${fmt(s.liveDabs.summary()).replace(".00", "")} | ${fmt(s.liveFrameMs.summary())} | ${fmt(s.frameIntervalMs.summary())} | ${fmt(lat)} |"
            log(line)
            report.appendLine(line)
        }
        fun path(n: Int, rows: Int = 1): List<AppSelfTest.PenSample> {
            val (ax, ay) = at(0.15f, 0.35f); val (bx, by) = at(0.85f, 0.75f)
            return (0 until n).map { i ->
                val u = i / (n - 1f)
                val row = (u * rows).toInt().coerceAtMost(rows - 1)
                val f = u * rows - row
                val x = ax + ((bx - ax) * (if (row % 2 == 0) f else 1f - f)).toInt()
                val y = ay + (by - ay) * row / rows.coerceAtLeast(1) + (kotlin.math.sin(u * 40f) * 18).toInt()
                AppSelfTest.PenSample(x, y, (300 + 600 * kotlin.math.abs(kotlin.math.sin(u * 7f))).toInt(), tiltX = 20)
            }
        }
        val header = "| Pass | Brush | New dabs per frame (median / p95) | Stamp prepare ms (median / p95) | Frame interval ms (median / p95) | Sample-to-drawn ms (median / p95) |"
        report.appendLine(header)
        report.appendLine("| --- | --- | --- | --- | --- | --- |")
        for (zoom in listOf(1f, 2.5f)) {
            onEdt { e.viewport.zoomBy(zoom / e.viewport.relativeZoom, e.viewport.viewWidth / 2, e.viewport.viewHeight / 2) }
            Thread.sleep(600)
            for (id in listOf(BrushIds.PEN) + BrushIds.INK_ALL + BrushIds.STAMP_ALL) pass("zoom ${(zoom * 100).toInt()} %", id, path(260))
            onEdt { e.undo() } // keep the page light between passes
        }
        // Stress: a 6 s chalk scribble at 250 %.
        pass("zoom 250 %, 6 s scribble", BrushIds.STAMP_CHALK, path(1400, rows = 5))
        shot("23-stamp-latency")
        File(AppSelfTest.outDir(), "selftest-stamp-latency.txt").writeText(report.toString())
        check("latency measured", report.lines().size > 10)
        onEdt { e.viewport.resetZoom() }
        onEdt { app.closeNotebook() }
    }

    /** Dark pixels (luminance under 200) in a screen rectangle. */
    private fun AppSelfTest.inked(x: Int, y: Int, w: Int, h: Int): Int {
        val img = capture(x, y, w, h)
        var n = 0
        for (yy in 0 until img.height) for (xx in 0 until img.width) {
            val c = img.getRGB(xx, yy)
            val l = ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10
            if (l < 200) n++
        }
        return n
    }

    /** An S-curve from ([ax], [ay]) to ([bx], [ay]): pressure up then down, the pen tilting over in the second half. */
    private fun penCurve(ax: Int, ay: Int, bx: Int, amp: Int = 12, n: Int = 70): List<AppSelfTest.PenSample> = (0 until n).map { i ->
        val u = i / (n - 1f)
        AppSelfTest.PenSample(
            ax + ((bx - ax) * u).toInt(), ay + (kotlin.math.sin(u * 6.283f) * amp).toInt(),
            (120 + 900 * kotlin.math.sin(u * 3.1416f)).toInt(), tiltX = if (u > 0.5f) ((u - 0.5f) * 110).toInt() else 0,
        )
    }

    /** Keys and the settings panel of a stamp brush. */
    private fun AppSelfTest.stampSettings(e: EditorState) {
        val (cx, cy) = at(0.5f, 0.5f)
        java.awt.Robot().mouseMove(cx, cy)
        Thread.sleep(100)
        onEdt { e.tools.selectPen(BrushIds.INK_FOUNTAIN); e.tools.tool = Tool.Pen }
        key(java.awt.event.KeyEvent.VK_B)
        check("B picks a textured brush", onEdt { BrushIds.isStamp(e.tools.penBrushId) }, onEdt { e.tools.penBrushId })
        val first = onEdt { e.tools.penBrushId }
        key(java.awt.event.KeyEvent.VK_B)
        val second = onEdt { e.tools.penBrushId }
        key(java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_B)
        check("B / Shift+B step through the brushes", second != first && onEdt { e.tools.penBrushId } == first)
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_D)
        check("Ctrl+Shift+D duplicates the preset", onEdt { e.tools.penConfig.stampVariants.size == 2 && !StampConfig.active(e.tools.penConfig).isBuiltIn })
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_P)
        check("Ctrl+Shift+P opens the brush's settings", waitFor("panel") { (app.shell.sheet as? ShellSheetPage.PenOptions)?.brushId == first })
        Thread.sleep(600)
        shot("24-stamp-pen-options")
        onEdt { app.shell.closeSheet() }
        Thread.sleep(300)
    }

    /** Undo, redo, partial erase, lasso move and scale, PNG and PDF export of stamp strokes. */
    private fun AppSelfTest.stampEdits(e: EditorState, page: String) {
        val (cx, cy) = at(0.5f, 0.5f)
        java.awt.Robot().mouseMove(cx, cy)
        Thread.sleep(100)
        // Undo and redo the mouse stroke.
        val n = onEdt { e.strokes(page).size }
        val last = onEdt { e.strokes(page).last() }
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_Z)
        check("Ctrl+Z undoes a stamp stroke", waitFor("undo") { e.strokes(page).size == n - 1 })
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_Y)
        check("Ctrl+Y brings it back unchanged", waitFor("redo") { e.strokes(page).size == n } && onEdt { e.strokes(page).last() } == last)
        // Partial erase through the middle of the paint stroke (row 3).
        onEdt { e.tools.tool = Tool.Eraser; e.tools.eraserMode = EraserMode.Partial }
        val (ex, ey) = at(0.47f, 0.5f - 0.06f)
        val (_, ey2) = at(0.47f, 0.5f + 0.06f)
        injectPenPath(listOf(ex to ey, ex to ey2))
        Thread.sleep(400)
        val paint = onEdt { e.strokes(page).filter { it.brush.brushId == BrushIds.STAMP_PAINT } }
        check("partial erase cuts the paint stroke in two", paint.size == 2, "${paint.size} pieces")
        check("the second piece carries on with the stroke's own dabs", paint.size == 2 && paint.any { it.brush.stamp?.start != null })
        val (lx, ly) = at(0.3f, 0.5f)
        check("the remaining paint is still on screen", inked(lx - 20, ly - 30, 60, 60) > 100)
        // Lasso the chalk row (row 4) and move it down while scaling it up.
        onEdt { e.tools.tool = Tool.Pen }
        val chalk = onEdt { e.strokes(page).first { it.brush.brushId == BrushIds.STAMP_CHALK } }
        val idsBefore = onEdt { e.strokes(page).map { it.id }.toSet() }
        onEdt {
            val b = chalk.bounds()
            e.selectInLasso(page, floatArrayOf(b.left, b.top, b.right, b.top, b.right, b.bottom, b.left, b.bottom))
            e.transformSelection(Affine.translate(0f, 30f).after(Affine.scale(1.2f, b.left, b.top)))
            e.selection = null
        }
        Thread.sleep(400)
        val moved = onEdt { e.strokes(page).firstOrNull { it.brush.brushId == BrushIds.STAMP_CHALK && it.id !in idsBefore } }
        check(
            "lasso move and scale keeps the chalk's seed and moves its grain",
            moved != null && moved.brush.stamp?.seed == chalk.brush.stamp?.seed && moved.brush.stamp?.frame?.isIdentity == false &&
                kotlin.math.abs(moved.brush.baseWidth - chalk.brush.baseWidth * 1.2f) < 0.01f,
            "moved ${moved?.brush?.stamp}",
        )
        shot("22-stamp-edits")
        // Exports draw the stamp strokes.
        val out = File(files.home, "exports").apply { mkdirs() }
        val nb = onEdt { app.library.notebooks.first { it.title == "Brushes" } }
        val pdf = File(out, "brushes.pdf")
        await(actions.exportTo(nb.id, nb.title, ExportFormat.Pdf, pdf), "PDF export")
        PdfFiles.open(pdf).use { doc ->
            val images = doc.getPage(0).resources.xObjectNames.count { doc.getPage(0).resources.isImageXObject(it) }
            val count = onEdt { e.strokes(page).size }
            check("the PDF has one image per stamp stroke", images == count, "$images images, $count strokes")
            ImageIO.write(PdfFiles.render(doc, org.apache.pdfbox.rendering.PDFRenderer(doc), 0, 1200), "png", File(AppSelfTest.outDir(), "selftest-stamp-export-pdf.png"))
        }
        val pngDir = File(out, "brushes-png")
        await(actions.exportTo(nb.id, nb.title, ExportFormat.Png, pngDir), "PNG export")
        val png = pngDir.listFiles()!!.first { it.name.endsWith(".png") }
        val img = ImageIO.read(png)
        png.copyTo(File(AppSelfTest.outDir(), "selftest-stamp-export-png.png"), overwrite = true)
        // The pencil stroke (row 0) is in the PNG where it is on the page.
        val pencil = onEdt { e.strokes(page).first { it.brush.brushId == BrushIds.STAMP_PENCIL } }
        val sc = img.width / onEdt { e.pages[0].width }
        var dark = 0
        val b = pencil.points.bounds()
        for (y in (b.top * sc).toInt() - 4..(b.bottom * sc).toInt() + 4) for (x in (b.left * sc).toInt()..(b.right * sc).toInt()) {
            val c = img.getRGB(x, y)
            if ((c shr 16 and 0xFF) < 200) dark++
        }
        check("the PNG has the pencil stroke", dark > 300, "$dark dark px")
    }

    /** Brush engine part 1: every stamp brush through the real window. */
    private fun AppSelfTest.stampBrushes() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Brushes", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        check("the six stamp brushes are in the pen picker", onEdt { e.tools.pens.count { BrushIds.isStamp(it.brushId) } } == 6)
        for ((k, id) in BrushIds.STAMP_ALL.withIndex()) {
            onEdt { e.tools.selectPen(id) }
            val y = 0.2f + k * 0.1f
            val (ax, ay) = at(0.25f, y)
            val (bx, _) = at(0.7f, y)
            val before = onEdt { e.strokes(page).size }
            injectPenSamples(penCurve(ax, ay, bx))
            check("$id: the pen draws a stroke", waitFor("stroke") { e.strokes(page).size == before + 1 })
            Thread.sleep(250)
            val st = onEdt { e.strokes(page).last() }
            val spec = st.brush.stamp
            check(
                "$id: stored with its preset and a seed from its id",
                st.brush.brushId == id && spec != null && spec.seed == StampSeed.fromId(st.id) && spec.version >= 1,
                "brush ${st.brush}",
            )
            val ink = inked(ax - 10, ay - 40, bx - ax + 20, 80)
            check("$id: ink on screen", ink > 200, "$ink dark px")
        }
        shot("20-stamp-brushes")
        // The mouse draws stamp brushes too.
        onEdt { e.tools.selectPen(BrushIds.STAMP_CHALK) }
        val (mx, my) = at(0.75f, 0.25f)
        val (nx, ny) = at(0.9f, 0.6f)
        val before = onEdt { e.strokes(page).size }
        mouseStroke(mx, my, nx, ny)
        check("the mouse draws a chalk stroke", waitFor("mouse stroke") { e.strokes(page).size == before + 1 })
        Thread.sleep(300)
        check("mouse chalk on screen", inked(minOf(mx, nx) - 10, my, kotlin.math.abs(nx - mx) + 20, ny - my) > 100)
        stampEdits(e, page)
        stampSettings(e)
        // 800 %: zoom in on the pencil stroke; the dry images re-render at the new zoom.
        val (px, py) = at(0.47f, 0.2f)
        val (ox, oy) = canvasToScreen(0f, 0f)
        onEdt { e.viewport.zoomBy(8f / e.viewport.relativeZoom, (px - ox).toFloat(), (py - oy).toFloat()) }
        Thread.sleep(1500)
        check("zoomed to 800 %", onEdt { kotlin.math.abs(e.viewport.relativeZoom - 8f) < 0.05f }, "zoom ${onEdt { e.viewport.relativeZoom }}")
        shot("21-stamp-zoom-800")
        onEdt { e.viewport.resetZoom() }
        Thread.sleep(500)
        onEdt { app.closeNotebook() }
    }

    /** Batch C item 3 through the real window. */
    private fun AppSelfTest.laser() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Laser", Template.Lined, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        val (cx, cy) = at(0.5f, 0.5f)
        java.awt.Robot().mouseMove(cx, cy)
        Thread.sleep(100)
        key(java.awt.event.KeyEvent.VK_L)
        check("L picks the laser", onEdt { e.tools.tool } == Tool.Laser)
        onEdt { app.settings.updateLaser(e.laser, fadeMs = 1500) }
        val wave = (0..24).map { k -> val (x, y) = at(0.25f + k * 0.02f, 0.4f); x to y + ((k % 6) - 3) * 12 }
        mousePath(wave)
        val mouseTrail = onEdt { e.laser.visibleTrails.sumOf { it.size } }
        check("the mouse draws a laser trail", mouseTrail > 5, "points=$mouseTrail")
        val (px0, py) = at(0.3f, 0.6f)
        val (px1, _) = at(0.7f, 0.6f)
        injectPenPath((0..48).map { k -> px0 + (px1 - px0) * k / 48 to py + (90 * kotlin.math.sin(k / 48.0 * 3 * Math.PI)).toInt() })
        Thread.sleep(120)
        check("the pen draws a laser trail", onEdt { e.laser.visibleTrails.size } >= 1 && onEdt { e.laser.visibleTrails.last().size } > 5)
        shot("17-laser")
        check("the laser wrote nothing and made no undo step", onEdt { e.strokes(page).isEmpty() && e.elements(page).isEmpty() && !e.canUndo })
        Thread.sleep(1900)
        check("the trail has faded after 1.5 s", onEdt { e.laser.visibleTrails.isEmpty() && !e.laser.animating }, "trails=${onEdt { e.laser.visibleTrails.size }}")
        shot("18-laser-faded")
        onEdt { app.closeNotebook() }
    }

    /**
     * Recall tape through the real window: lay tape with the pen and the mouse, the first-tape
     * hint, the tape bar (a real click on Lift, pen taps on the bar not reaching the page),
     * colour and width, delete from the bar, with the Delete key, with the eraser (pen) and from
     * the list, remove all on the page and in the notebook, with undo and redo after each.
     */
    private fun AppSelfTest.recallTape() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Recall tape", Template.Lined, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        fun tapes() = onEdt { e.elements(page).filter { it.type == ElementKind.Tape } }
        fun all() = onEdt { e.allTapes().size }
        val (cx, cy) = at(0.5f, 0.5f)
        java.awt.Robot().mouseMove(cx, cy)
        Thread.sleep(100)
        key(java.awt.event.KeyEvent.VK_T)
        check("T picks the Tape tool", onEdt { e.tools.tool } == Tool.Tape)
        onEdt { e.tapeHintSeen = false; e.hint = null }

        log("== lay with the pen: selected, bar and hint")
        val (l, t) = at(0.3f, 0.45f)
        val (r, b) = at(0.6f, 0.5f)
        injectPenPath(listOf(l to t, r to b))
        Thread.sleep(500)
        val tape = tapes().singleOrNull()
        check("pen drag lays tape", tape != null, "tapes=${tapes().size}")
        check("the new tape is selected", onEdt { e.selectedTape?.id } == tape?.id)
        check("the first-tape hint shows", onEdt { e.hint } == TAPE_FIRST_HINT)
        check("the tape bar is on screen", waitFor("bar") { e.blockedBy("tape") != null })
        shot("19-tape-bar")
        val bar = onEdt { e.blockedBy("tape") }!!
        // A real mouse click on the bar's first button (Lift).
        val (lx, ly) = canvasToScreen(bar.left + 24f, (bar.top + bar.bottom) / 2f)
        mouseStroke(lx, ly, lx, ly)
        Thread.sleep(300)
        check("clicking Lift on the bar lifts the tape", tape != null && onEdt { tape.id in e.revealed })
        // A pen tap on the bar must not lay or lift tape under it.
        val revealedBefore = onEdt { e.revealed }
        val (bx, by) = canvasToScreen((bar.left + bar.right) / 2f, (bar.top + bar.bottom) / 2f)
        injectPenPath(listOf(bx to by))
        Thread.sleep(300)
        check("a pen tap on the bar does not reach the page", tapes().size == 1 && onEdt { e.selectedTape != null })
        log("revealed before/after pen tap on bar: ${revealedBefore.size}/${onEdt { e.revealed.size }}")

        log("== colour and width (bar actions), undo and redo")
        onEdt { e.recolorTape(page, tape!!.id, TAPE_COLORS[3]) }
        check("recoloured", tapes().single().color == TAPE_COLORS[3])
        val w0 = tapes().single().tapeWidth
        onEdt { e.resizeTape(page, tape!!.id, tapeWidthStep(w0, up = true)) }
        check("wider", tapes().single().tapeWidth > w0)
        onEdt { e.undo(); e.undo() }
        check("undo restores colour and width", tapes().single().let { it.color == tape!!.color && it.tapeWidth == w0 })
        onEdt { e.redo(); e.redo() }
        check("redo applies them again", tapes().single().color == TAPE_COLORS[3] && tapes().single().tapeWidth > w0)

        log("== delete from the bar")
        onEdt { e.deleteTape(page, tape!!.id) }
        check("bar Delete removes it", tapes().isEmpty())
        check("the bar closes", waitFor("bar gone") { e.blockedBy("tape") == null })
        onEdt { e.undo() }
        check("undo brings it back", tapes().size == 1)

        log("== Delete key")
        val (mx, my) = at(0.45f, 0.475f)
        injectPenPath(listOf(mx to my)) // pen tap: select (and lift)
        Thread.sleep(300)
        check("pen tap selects the tape", onEdt { e.selectedTape?.id } == tape?.id)
        key(java.awt.event.KeyEvent.VK_DELETE)
        check("the Delete key removes the selected tape", tapes().isEmpty())
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_Z)
        check("Ctrl+Z brings it back", tapes().size == 1)
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_Y)
        check("Ctrl+Y removes it again", tapes().isEmpty())
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_Z)

        log("== eraser (pen)")
        onEdt { e.tools.tool = Tool.Eraser; e.tools.eraseTape = true }
        val (ex0, ey) = at(0.2f, 0.475f)
        val (ex1, _) = at(0.7f, 0.475f)
        injectPenPath(listOf(ex0 to ey, ex1 to ey))
        Thread.sleep(400)
        check("the pen eraser removes tape", tapes().isEmpty())
        onEdt { e.undo() }
        check("undo brings it back", tapes().size == 1)
        onEdt { e.tools.eraseTape = false }
        injectPenPath(listOf(ex0 to ey, ex1 to ey))
        Thread.sleep(400)
        check("with Erase tape off the eraser leaves it", tapes().size == 1)
        onEdt { e.tools.eraseTape = true; e.tools.tool = Tool.Tape }

        log("== lay with the mouse, the list and remove all")
        val (ml, mt) = at(0.3f, 0.65f)
        val (mr, mb) = at(0.55f, 0.7f)
        mousePath(listOf(ml to mt, mr to mb))
        Thread.sleep(400)
        check("mouse drag lays tape", tapes().size == 2, "tapes=${tapes().size}")
        val p2 = onEdt { e.addPage(0); e.pages[1].id }
        onEdt { e.perform(listOf(TapeOp.PutElement(p2, TapeElement("t2", ElementKind.Tape.id, 50f, 50f, 120f, 20f, color = TAPE_COLORS[1])))) }
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_T)
        check("Ctrl+Shift+T opens the Recall menu", waitFor("recall menu") { e.recallOpen })
        check("the list has one row per tape", all() == 3)
        shot("20-recall-menu")
        val first = onEdt { e.allTapes().first() }
        onEdt { e.setTapeLifted(first.tape.id, true) }
        check("Show lifts it", onEdt { e.allTapes().first().lifted })
        onEdt { e.setTapeLifted(first.tape.id, false) }
        onEdt { e.deleteTape(first.pageId, first.tape.id) }
        check("Delete in the list removes it", all() == 2)
        onEdt { e.undo() }
        check("undo brings it back", all() == 3)
        onEdt { e.removeAllTape(page) }
        check("remove all on this page", all() == 1 && tapes().isEmpty())
        onEdt { e.undo() }
        check("undo restores the page's tape in one step", all() == 3)
        onEdt { e.removeAllTape(null) }
        check("remove all in the notebook", all() == 0)
        onEdt { e.undo() }
        check("undo restores every tape", all() == 3)
        onEdt { e.redo() }
        check("redo removes them again", all() == 0)
        onEdt { e.recallOpen = false }
        Thread.sleep(300)
        onEdt { app.closeNotebook() }
    }

    /** Depth batch: the new shortcuts in the real window, and picking a colour off the page. */
    private fun AppSelfTest.depthTools() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Depth", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val k = java.awt.event.KeyEvent.VK_SHIFT
        val ctrl = java.awt.event.KeyEvent.VK_CONTROL
        val red = 0xFFD81E1E.toInt()
        val black = 0xFF111111.toInt()
        onEdt { e.tools.selectPen(BrushIds.INK_PEN); e.tools.updateConfig(e.tools.penConfig.copy(color = red, width = 8f)) }
        val (ax, ay) = at(0.35f, 0.4f)
        val (bx, _) = at(0.65f, 0.4f)
        mouseStroke(ax, ay, bx, ay)
        Thread.sleep(400)
        val mx = (ax + bx) / 2
        for (device in listOf("mouse", "pen")) {
            onEdt { e.tools.updateConfig(e.tools.penConfig.copy(color = black)) }
            key(java.awt.event.KeyEvent.VK_I)
            check("I selects the eyedropper ($device)", onEdt { e.tools.tool } == Tool.Eyedropper)
            if (device == "mouse") mouseStroke(mx, ay, mx + 1, ay) else injectPenPath(listOf(mx to ay, mx + 1 to ay))
            Thread.sleep(400)
            val got = onEdt { e.tools.penColor }
            check("the $device picks the ink's colour and returns to the pen", got == red && onEdt { e.tools.tool } == Tool.Pen, "colour %08x".format(got))
        }
        key(ctrl, k, java.awt.event.KeyEvent.VK_W)
        // Desk opens the pen tray, which holds the width control.
        Thread.sleep(300)
        check("Ctrl+Shift+W opens the width control", onEdt { e.widthMenuOpen || app.shell.popover == "pen" })
        Thread.sleep(400)
        shot("30-width-menu")
        onEdt { e.widthMenuOpen = false; app.shell.popover = null }
        Thread.sleep(300)
        key(ctrl, k, java.awt.event.KeyEvent.VK_C)
        check("Ctrl+Shift+C opens the colour picker", onEdt { e.colorPickerOpen || app.shell.sheet == ShellSheetPage.Colour })
        Thread.sleep(500)
        shot("31-colour-picker")
        onEdt { e.colorPickerOpen = false; app.shell.closeSheet() }
        Thread.sleep(400)
        key(java.awt.event.KeyEvent.VK_E)
        val mode = onEdt { e.tools.eraserMode }
        key(k, java.awt.event.KeyEvent.VK_E)
        check("Shift+E switches stroke and point eraser", onEdt { e.tools.eraserMode } != mode)
        val size = onEdt { e.tools.eraserRadiusDp }
        key(java.awt.event.KeyEvent.VK_CLOSE_BRACKET)
        check("] makes the eraser bigger", onEdt { e.tools.eraserRadiusDp } > size)
        key(ctrl, k, java.awt.event.KeyEvent.VK_E)
        check("Ctrl+Shift+E goes to the next filter", onEdt { e.tools.eraserFilter } == EraserFilter.PenOnly)
        key(ctrl, k, java.awt.event.KeyEvent.VK_E)
        mouseStroke(mx, ay - 30, mx, ay + 30)
        Thread.sleep(400)
        check("the highlighter-only eraser leaves pen ink", onEdt { e.strokes(e.pages[0].id).size } == 1)
        shot("32-eraser")
        onEdt { e.tools.eraserConfig = EraserConfig(); e.tools.tool = Tool.Pen; app.closeNotebook() }
    }

    /** Undo, redo and the history panel through the real keyboard, and the history coming back after the notebook is reopened. */
    private fun AppSelfTest.history() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("History", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        var e = onEdt { app.editor!! }
        val id = onEdt { e.notebookId }
        val page = onEdt { e.pages[0].id }
        val ctrl = java.awt.event.KeyEvent.VK_CONTROL
        val shift = java.awt.event.KeyEvent.VK_SHIFT
        onEdt { e.tools.selectPen(BrushIds.INK_PEN) }
        for (k in 0 until 3) {
            val (x0, y0) = at(0.3f, 0.3f + 0.1f * k)
            val (x1, _) = at(0.6f, 0.3f)
            mouseStroke(x0, y0, x1, y0)
            Thread.sleep(300)
        }
        check("three strokes are three steps", onEdt { e.undoCount } == 3 && onEdt { e.strokes(page).size } == 3, "steps=${onEdt { e.undoCount }}")
        key(ctrl, java.awt.event.KeyEvent.VK_Z)
        check("Ctrl+Z undoes the last stroke", waitFor("undo") { e.strokes(page).size == 2 })
        key(ctrl, java.awt.event.KeyEvent.VK_Y)
        check("Ctrl+Y redoes it", waitFor("redo") { e.strokes(page).size == 3 })
        key(ctrl, java.awt.event.KeyEvent.VK_Z)
        key(ctrl, shift, java.awt.event.KeyEvent.VK_Z)
        check("Ctrl+Shift+Z redoes it too", waitFor("redo2") { e.strokes(page).size == 3 })
        key(ctrl, java.awt.event.KeyEvent.VK_H)
        check("Ctrl+H opens the history panel", waitFor("panel") { e.historyOpen })
        Thread.sleep(500)
        shot("33-history-panel")
        onEdt { e.jumpTo(1) }
        check("tapping the first step in the list goes back to it", onEdt { e.strokes(page).size } == 1 && onEdt { e.redoCount } == 2)
        key(ctrl, java.awt.event.KeyEvent.VK_H)
        check("Ctrl+H closes the panel", waitFor("panel closed") { !e.historyOpen })
        onEdt { e.undo() }
        onEdt { app.closeNotebook() }
        waitFor("library again") { app.screen == Screen.Library }
        Thread.sleep(600)
        onEdt { app.openNotebook(id) }
        check("the notebook opens again", waitFor("editor again") { app.editor != null && app.screen is Screen.Notebook && app.editor?.notebookId == id })
        e = onEdt { app.editor!! }
        check("undo and redo are still there: 0 steps to undo, 3 to redo", waitFor("history restored") { e.undoCount == 0 && e.redoCount == 3 }, "undo=${onEdt { e.undoCount }} redo=${onEdt { e.redoCount }}")
        key(ctrl, java.awt.event.KeyEvent.VK_Y)
        check("Ctrl+Y after reopening redoes", waitFor("redo after reopen") { e.strokes(page).size == 1 })
        onEdt { app.closeNotebook() }
    }

    /** Zoom and page shortcuts through the real keyboard, the pages grid, a page size change, and the zoom coming back after reopening. */
    private fun AppSelfTest.pagesAndZoom() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Pages and zoom", Template.Lined, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        var e = onEdt { app.editor!! }
        val id = onEdt { e.notebookId }
        val ctrl = java.awt.event.KeyEvent.VK_CONTROL
        val shift = java.awt.event.KeyEvent.VK_SHIFT
        onEdt { e.insertBlankPage(1); e.insertBlankPage(2); e.insertBlankPage(3) }
        Thread.sleep(300)
        // A first click gives the page keyboard focus; a lasso over blank paper changes nothing.
        onEdt { e.tools.tool = Tool.Lasso }
        run { val (x0, y0) = at(0.2f, 0.9f); val (x1, _) = at(0.4f, 0.9f); mouseStroke(x0, y0, x1, y0 + 30) }
        Thread.sleep(300)
        onEdt { e.tools.tool = Tool.Pen }
        key(ctrl, java.awt.event.KeyEvent.VK_2)
        check("Ctrl+2 zooms to 200 %", waitFor("zoom 200") { kotlin.math.abs(e.viewport.relativeZoom - 2f) < 0.02f }, "zoom=${onEdt { e.viewport.relativeZoom }}")
        key(ctrl, java.awt.event.KeyEvent.VK_0)
        check("Ctrl+0 fits the width", waitFor("fit width") { kotlin.math.abs(e.viewport.relativeZoom - 1f) < 0.02f })
        key(ctrl, java.awt.event.KeyEvent.VK_9)
        check("Ctrl+9 fits the page", waitFor("fit page") { e.viewport.scale <= e.viewport.fitPageScale(e.viewport.currentPage) + 0.01f && e.viewport.relativeZoom < 1f })
        shot("34-fit-page")
        key(java.awt.event.KeyEvent.VK_END)
        check("End goes to the last page", waitFor("last page") { e.viewport.currentPage == e.pages.size - 1 })
        key(java.awt.event.KeyEvent.VK_HOME)
        check("Home goes to the first page", waitFor("first page") { e.viewport.currentPage == 0 })
        key(ctrl, java.awt.event.KeyEvent.VK_G)
        check("Ctrl+G opens Go to page", waitFor("goto") { e.goToPageOpen })
        onEdt { e.goToPageOpen = false }
        // The dialog counter drops when the dialog leaves the composition, a frame later: keys sent before that are refused.
        waitFor("go to page dialog gone") { e.dialogsOpen == 0 }
        key(ctrl, shift, java.awt.event.KeyEvent.VK_G)
        check("Ctrl+Shift+G opens the pages grid", waitFor("grid") { e.pagesOpen })
        Thread.sleep(600)
        shot("35-pages-grid")
        onEdt { e.pagesOpen = false }
        val first = onEdt { e.pages[0].id }
        onEdt { e.setPagesSize(setOf(first), PageSize(842f, 595f)) }
        check("page 1 is landscape now", onEdt { e.pages[0].width } == 842f && onEdt { e.viewport.layout.widths[0] } == 842f)
        onEdt { e.undo() }
        check("undo puts the page size back", onEdt { e.pages[0].width } == 595f)
        waitFor("pages grid gone") { e.dialogsOpen == 0 }
        // The page takes the keyboard back one frame after a panel closes (TabKeysTest); a key sent before that is lost.
        Thread.sleep(150)
        val n = onEdt { e.pages.size }
        key(ctrl, java.awt.event.KeyEvent.VK_ENTER)
        check("Ctrl+Enter adds a page", waitFor("new page") { e.pages.size == n + 1 })
        onEdt { e.viewport.zoomTo(3f, animated = false) }
        val page = onEdt { e.viewport.currentPage }
        onEdt { app.closeNotebook() }
        waitFor("library again") { app.screen == Screen.Library }
        Thread.sleep(800)
        onEdt { app.openNotebook(id) }
        check("the notebook opens again", waitFor("editor again") { app.editor != null && app.screen is Screen.Notebook && app.editor?.notebookId == id })
        e = onEdt { app.editor!! }
        Thread.sleep(800)
        check("zoom is remembered", waitFor("zoom back") { kotlin.math.abs(e.viewport.relativeZoom - 3f) < 0.05f }, "zoom=${onEdt { e.viewport.relativeZoom }}")
        check("the page is remembered", onEdt { e.viewport.currentPage } == page, "page=${onEdt { e.viewport.currentPage }} expected=$page")
        onEdt { app.closeNotebook() }
    }

    /** The keys added by the pages/zoom, lasso/shapes/text and PDF batches, pressed through the real keyboard on a 3-page text PDF. */
    private fun AppSelfTest.newKeys() {
        waitFor("library") { app.screen == Screen.Library }
        val src = File(files.home, "selftest-keys.pdf")
        PDDocument().use { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (i in 1..3) {
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText(); cs.setFont(font, 24f); cs.newLineAtOffset(60f, 760f)
                    cs.showText(if (i == 2) "Nothing here page $i" else "The needle is on page $i")
                    cs.endText()
                }
            }
            doc.save(src)
        }
        actions.importPdfFrom(src)
        check("PDF notebook opens", waitFor("pdf editor", 15000) { app.editor?.state?.meta?.pdf != null && app.screen is Screen.Notebook })
        Thread.sleep(1500)
        val e = onEdt { app.editor!! }
        val ctrl = java.awt.event.KeyEvent.VK_CONTROL
        val shift = java.awt.event.KeyEvent.VK_SHIFT
        check("PDF text is available for search", waitFor("pdf text", 10000) { e.pdfText != null })
        // A first click gives the page keyboard focus (the other steps get it from their first stroke); a lasso over blank paper changes nothing.
        onEdt { e.tools.tool = Tool.Lasso }
        run { val (x0, y0) = at(0.2f, 0.9f); val (x1, _) = at(0.4f, 0.9f); mouseStroke(x0, y0, x1, y0 + 30) }
        Thread.sleep(300)
        onEdt { e.tools.tool = Tool.Pen }
        // Zoom and page keys.
        key(ctrl, java.awt.event.KeyEvent.VK_0)
        waitFor("fit width") { kotlin.math.abs(e.viewport.relativeZoom - 1f) < 0.02f }
        val z0 = onEdt { e.viewport.relativeZoom }
        key(ctrl, java.awt.event.KeyEvent.VK_EQUALS)
        check("Ctrl+= zooms in", waitFor("zoom in") { e.viewport.relativeZoom > z0 + 0.05f }, "zoom=${onEdt { e.viewport.relativeZoom }}")
        key(ctrl, java.awt.event.KeyEvent.VK_MINUS)
        check("Ctrl+- zooms out again", waitFor("zoom out") { e.viewport.relativeZoom <= z0 + 0.02f }, "zoom=${onEdt { e.viewport.relativeZoom }}")
        key(ctrl, java.awt.event.KeyEvent.VK_9)
        waitFor("fit page") { e.viewport.relativeZoom < 1f }
        key(java.awt.event.KeyEvent.VK_PAGE_DOWN)
        check("Page Down goes to page 2", waitFor("page 2") { e.viewport.currentPage == 1 }, "page=${onEdt { e.viewport.currentPage }}")
        key(java.awt.event.KeyEvent.VK_PAGE_UP)
        check("Page Up goes back to page 1", waitFor("page 1") { e.viewport.currentPage == 0 })
        key(java.awt.event.KeyEvent.VK_END)
        check("End goes to the last page", waitFor("last") { e.viewport.currentPage == 2 })
        key(java.awt.event.KeyEvent.VK_HOME)
        check("Home goes to the first page", waitFor("first") { e.viewport.currentPage == 0 })
        // Search: Ctrl+F, type, F3 / Shift+F3.
        key(ctrl, java.awt.event.KeyEvent.VK_F)
        check("Ctrl+F opens the search panel", waitFor("search panel") { e.pdfPanel == PdfTab.Search })
        onEdt { e.pdfSearch.query = "needle"; e.pdfSearch.search() }
        check("search finds the word on pages 1 and 3", waitFor("hits", 10000) { !e.pdfSearch.running && e.pdfSearch.hits.size == 2 }, "hits=${onEdt { e.pdfSearch.hits.size }}")
        onEdt { e.pdfSearch.next() }
        val a = onEdt { e.pdfSearch.current }
        key(java.awt.event.KeyEvent.VK_F3)
        val b = onEdt { e.pdfSearch.current }
        check("F3 moves to the next match", a != b, "a=$a b=$b")
        key(shift, java.awt.event.KeyEvent.VK_F3)
        check("Shift+F3 moves back", onEdt { e.pdfSearch.current } == a, "now=${onEdt { e.pdfSearch.current }}")
        shot("36-pdf-search")
        key(java.awt.event.KeyEvent.VK_ESCAPE)
        check("Esc closes the search panel", waitFor("search closed") { e.pdfPanel == null })
        check("Esc leaves the notebook open", onEdt { app.screen is Screen.Notebook })
        // Bookmark: Ctrl+B on and off, with undo.
        key(java.awt.event.KeyEvent.VK_HOME)
        waitFor("first again") { e.viewport.currentPage == 0 }
        val p1 = onEdt { e.pages[0].id }
        key(ctrl, java.awt.event.KeyEvent.VK_B)
        check("Ctrl+B bookmarks the page", waitFor("bookmark on") { e.isBookmarked(p1) })
        key(ctrl, java.awt.event.KeyEvent.VK_Z)
        check("Ctrl+Z removes the bookmark", waitFor("bookmark undone") { !e.isBookmarked(p1) })
        key(ctrl, java.awt.event.KeyEvent.VK_Y)
        check("Ctrl+Y puts it back", waitFor("bookmark redone") { e.isBookmarked(p1) })
        key(ctrl, java.awt.event.KeyEvent.VK_B)
        check("Ctrl+B again removes it", waitFor("bookmark off") { !e.isBookmarked(p1) })
        key(ctrl, java.awt.event.KeyEvent.VK_B)
        waitFor("bookmark on again") { e.isBookmarked(p1) }
        key(ctrl, shift, java.awt.event.KeyEvent.VK_M)
        check("Ctrl+Shift+M opens the contents", waitFor("outline") { e.pdfPanel == PdfTab.Outline })
        Thread.sleep(400)
        shot("37-pdf-contents")
        key(java.awt.event.KeyEvent.VK_ESCAPE)
        check("Esc closes the contents", waitFor("outline closed") { e.pdfPanel == null })
        // Tool keys: S shape, N text, O lasso, P pen.
        key(java.awt.event.KeyEvent.VK_S)
        check("S selects the shape tool", waitFor("shape") { e.tools.tool == Tool.Shape })
        key(java.awt.event.KeyEvent.VK_N)
        check("N selects the text tool", waitFor("text") { e.tools.tool == Tool.Text })
        key(java.awt.event.KeyEvent.VK_O)
        check("O selects the lasso", waitFor("lasso") { e.tools.tool == Tool.Lasso })
        key(java.awt.event.KeyEvent.VK_P)
        check("P selects the pen", waitFor("pen") { e.tools.tool == Tool.Pen })
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library }
    }

    private fun AppSelfTest.key(vararg codes: Int) {
        // Keys go to the focused window: bring ours back first if something else took focus.
        if (!onEdt { window.isFocused }) { onEdt { window.toFront(); window.requestFocus() }; waitFor("window focus before a key", 3000) { window.isFocused } }
        val r = java.awt.Robot()
        for (c in codes) r.keyPress(c)
        for (c in codes.reversed()) r.keyRelease(c)
        Thread.sleep(250)
    }

    /** Batch C item 2, through the real window: keyboard shortcuts, the panel, and strokes drawn with the pen. */
    private fun AppSelfTest.penSettings() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Pen settings", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        onEdt { e.tools.selectPen(BrushIds.INK_FOUNTAIN) }
        val (fx, fy) = at(0.5f, 0.5f)
        java.awt.Robot().mouseMove(fx, fy)
        Thread.sleep(150)
        val before = onEdt { e.tools.penWidth }
        key(java.awt.event.KeyEvent.VK_CLOSE_BRACKET)
        key(java.awt.event.KeyEvent.VK_CLOSE_BRACKET)
        val after = onEdt { e.tools.penWidth }
        check("] makes the pen thicker", after > before, "width $before -> $after")
        key(java.awt.event.KeyEvent.VK_OPEN_BRACKET)
        check("[ makes it thinner", onEdt { e.tools.penWidth } < after)
        onEdt {
            e.tools.updateConfig(e.tools.penConfig.copy(tip = 0.3f, sensitivity = 0.5f, tilt = 0.2f, stability = 0.5f, color = 0xFF1E4FD8.toInt()))
        }
        key(java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_P)
        check("Ctrl+Shift+P opens the pen's settings", waitFor("panel") { e.penSettingsFor == BrushIds.INK_FOUNTAIN || (app.shell.sheet as? ShellSheetPage.PenOptions)?.brushId == BrushIds.INK_FOUNTAIN })
        Thread.sleep(500)
        shot("15-pen-settings")
        onEdt { e.penSettingsFor = null; app.shell.closeSheet() }
        Thread.sleep(400)
        val (ax, ay) = at(0.3f, 0.4f)
        val (bx, _) = at(0.7f, 0.4f)
        injectPenPath((0..12).map { k -> ax + (bx - ax) * k / 12 to ay + (if (k % 2 == 0) 3 else -3) })
        Thread.sleep(400)
        val s = onEdt { e.strokes(page).lastOrNull() }
        val cfg = onEdt { e.tools.penConfig }
        check("the stroke carries the pen's settings", s != null && s.brush.feel == cfg.feel && s.brush.baseWidth == cfg.width && s.brush.brushId == cfg.brushId,
            "stroke ${s?.brush}, pen ${cfg.feel} ${cfg.width}")
        onEdt { e.tools.selectPen(BrushIds.PENCIL) }
        onEdt { e.tools.selectPen(BrushIds.INK_FOUNTAIN) }
        check("switching pens away and back keeps the settings", onEdt { e.tools.penConfig } == cfg)
        onEdt { e.tools.updateConfig(e.tools.penConfig.copy(prediction = true)) }
        mouseStroke(ax, ay + 80, bx, ay + 80)
        Thread.sleep(300)
        // The predicted tail is drawn only: the stored stroke ends where the mouse was released.
        val (ox, _) = canvasToScreen(0f, 0f)
        val endX = onEdt { e.viewport.screenToPageX(0, (bx - ox).toFloat()) }
        val lastX = onEdt { e.strokes(page).last().points.let { p -> p.x(p.size - 1) } }
        check("a stroke drawn with prediction on is stored without the predicted tail", onEdt { e.strokes(page).size } == 2 && abs(lastX - endX) < 2f,
            "stroke ends at %.1f, mouse released at %.1f".format(lastX, endX))
        shot("16-pen-strokes")
        onEdt { app.closeNotebook() }
    }

    /**
     * Drags sticker boxes with the real mouse and the synthetic pen at several zoom levels and
     * box sizes, then measures the placed sticker twice: its stored rectangle mapped to the
     * screen, and the red pixels actually painted (captured from the screen). Both must stay
     * inside the dragged box.
     */
    private fun AppSelfTest.stickerSize() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Sticker size", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        onEdt { e.tools.tool = Tool.Sticker; e.tools.stickerName = "cross"; e.tools.stickerColor = Stickers.colors[1] }
        fun view() = onEdt { e.viewport.let { Triple(it.scale, it.offsetX, it.offsetY) } }
        for ((zoomName, rel) in listOf("fit" to 1f, "zoomed out" to 0.5f, "zoomed in" to 2.5f)) {
            fun setView() {
                onEdt {
                    val vp = e.viewport
                    vp.setTransform(vp.fitScale * rel, 0f, 0f)
                    vp.pan(vp.viewWidth * 0.25f - vp.pageOriginX(0), vp.viewHeight * 0.2f - vp.pageOriginY(0))
                }
                Thread.sleep(300)
            }
            setView()
            for (device in listOf("mouse", "pen")) {
                for ((w, h) in listOf(16 to 16, 30 to 22, 60 to 40, 160 to 110)) {
                    val name = "$zoomName ${w}x$h $device"
                    // A view that moves during the drag (a wheel turned by someone else) spoils the
                    // measurement, not the app: such an attempt is repeated.
                    var result: String? = null
                    for (attempt in 1..3) {
                        val v0 = view()
                        result = stickerDrag(e, page, w, h, device, "${zoomName.replace(' ', '-')}-${w}x$h")
                        if (view() == v0) break
                        log("  $name: the view moved during the drag (outside input?), retrying")
                        onEdt { while (e.elements(page).any { it.type == ElementKind.Sticker }) e.undo() }
                        setView()
                        result = "view moved"
                    }
                    check("$name sticker fills the dragged box", result == null, result ?: "")
                }
            }
        }
        onEdt { app.closeNotebook() }
    }

    /**
     * One sticker drag of [w] x [h] screen px with the mouse or the pen. Returns null when the
     * stored box and the painted pixels match the dragged box, else what was wrong. Undoes it.
     */
    private fun AppSelfTest.stickerDrag(e: EditorState, page: String, w: Int, h: Int, device: String, shotName: String): String? {
        val (cx0, cy0) = onEdt { e.viewport.let { vp -> vp.pageOriginX(0) + 40f to vp.pageOriginY(0) + 40f } }
        val (sx, sy) = canvasToScreen(cx0, cy0)
        val before = onEdt { e.elements(page).size }
        if (device == "mouse") mouseStroke(sx, sy, sx + w, sy + h) else injectPenPath(listOf(sx to sy, sx + w to sy + h))
        Thread.sleep(350)
        val placed = onEdt { e.elements(page).drop(before).lastOrNull { it.type == ElementKind.Sticker } } ?: return "no sticker placed"
        // Stored rectangle on screen, relative to the dragged box's top-left.
        val (l, t) = onEdt { e.viewport.let { canvasToScreen(it.pageToScreenX(0, placed.x), it.pageToScreenY(0, placed.y)) } }
        val (r, b) = onEdt { e.viewport.let { canvasToScreen(it.pageToScreenX(0, placed.x + placed.w), it.pageToScreenY(0, placed.y + placed.h)) } }
        // Painted pixels: bounding box of the red pixels around the dragged box.
        val margin = 80
        val img = capture(sx - margin, sy - margin, w + 2 * margin, h + 2 * margin)
        var pl = Int.MAX_VALUE; var pt = Int.MAX_VALUE; var pr = Int.MIN_VALUE; var pb = Int.MIN_VALUE
        for (yy in 0 until img.height) for (xx in 0 until img.width) {
            val c = img.getRGB(xx, yy)
            if ((c shr 16 and 0xFF) > 180 && (c shr 8 and 0xFF) < 110 && (c and 0xFF) < 110) {
                pl = minOf(pl, xx - margin); pt = minOf(pt, yy - margin); pr = maxOf(pr, xx - margin + 1); pb = maxOf(pb, yy - margin + 1)
            }
        }
        val painted = if (pl == Int.MAX_VALUE) "none" else "$pl,$pt..$pr,$pb"
        // The cross reaches 0.1..0.9 of its box on both axes.
        log("  $shotName $device: dragged ${w}x$h; stored ${r - l}x${b - t} at ${l - sx},${t - sy}; painted $painted (cross should span about ${(0.1f * w).toInt()}..${(0.9f * w).toInt()} x ${(0.1f * h).toInt()}..${(0.9f * h).toInt()}), zoom %.2f".format(onEdt { e.viewport.scale }))
        if (device == "mouse" && (w == 60 || w == 16)) {
            // A crop around the drag with the dragged box outlined in blue, for the report.
            val g = img.createGraphics()
            g.color = java.awt.Color(30, 136, 229)
            g.stroke = java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 1f, floatArrayOf(4f, 3f), 0f)
            g.drawRect(margin, margin, w - 1, h - 1)
            g.dispose()
            ImageIO.write(img, "png", File(AppSelfTest.outDir(), "sticker-$shotName.png"))
        }
        onEdt { e.undo() }
        Thread.sleep(150)
        val storedOk = abs(l - sx) <= 1 && abs(t - sy) <= 1 && abs(r - (sx + w)) <= 1 && abs(b - (sy + h)) <= 1
        val paintedOk = pl != Int.MAX_VALUE && pl >= -1 && pt >= -1 && pr <= w + 1 && pb <= h + 1
        return if (storedOk && paintedOk) null else "stored ${r - l}x${b - t} at ${l - sx},${t - sy}, painted $painted"
    }

    /** The new non-ink tools reach the shared gestures from the pen hook and from the mouse. */
    private fun AppSelfTest.batchB() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.library.createNotebook("Batch B self-test", Template.Blank, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        val e = onEdt { app.editor!! }
        val page = onEdt { e.pages[0].id }
        fun strokes() = onEdt { e.strokes(page) }
        fun elements() = onEdt { e.elements(page) }

        val (ax, ay) = at(0.4f, 0.3f)
        val (bx, _) = at(0.6f, 0.3f)
        injectPenPath(listOf(ax to ay, bx to ay))
        Thread.sleep(400)
        check("pen stroke stored", strokes().size == 1, "strokes=${strokes().size}")
        val x0 = strokes().firstOrNull()?.points?.x(0) ?: 0f

        log("== lasso with the pen")
        onEdt { e.tools.tool = Tool.Lasso }
        val (l, t) = at(0.33f, 0.24f)
        val (r, b) = at(0.67f, 0.36f)
        injectPenPath(listOf(l to t, r to t, r to b, l to b, l to t + 2))
        Thread.sleep(400)
        check("pen lasso selects the stroke", onEdt { e.selection?.strokeIds?.size } == 1, "selection=${onEdt { e.selection }}")
        val (cx, cy) = at(0.5f, 0.3f)
        injectPenPath(listOf(cx to cy, cx + 60 to cy, cx + 120 to cy))
        Thread.sleep(400)
        val moved = strokes().singleOrNull()?.points?.x(0) ?: 0f
        check("dragging the selection with the pen moves it", moved > x0 + 20f, "x %.1f -> %.1f".format(x0, moved))
        shot("11-lasso")

        log("== lasso with the mouse")
        onEdt { e.selection = null }
        mousePath(listOf(l to t, r + 140 to t, r + 140 to b, l to b, l to t + 2))
        Thread.sleep(400)
        check("mouse lasso selects the stroke", onEdt { e.selection?.strokeIds?.size } == 1, "selection=${onEdt { e.selection }}")
        onEdt { e.deleteSelection() }
        check("delete removes it", strokes().isEmpty())

        log("== lasso over part of a line")
        onEdt { e.tools.tool = Tool.Pen }
        val (px0, py) = at(0.2f, 0.3f)
        val (px1, _) = at(0.8f, 0.3f)
        injectPenPath(listOf(px0 to py, px1 to py))
        Thread.sleep(400)
        onEdt { e.tools.tool = Tool.Lasso }
        val (ql, qt) = at(0.45f, 0.26f)
        val (qr, qb) = at(0.55f, 0.34f)
        mousePath(listOf(ql to qt, qr to qt, qr to qb, ql to qb, ql to qt + 2))
        Thread.sleep(400)
        val box = onEdt { e.selectionBounds() }
        val pageW = onEdt { e.pages[0].width }
        check("small lasso selects only the middle", onEdt { e.selection?.splits?.size } == 1 && box != null && box.width < pageW * 0.2f, "bounds=$box")
        onEdt { e.deleteSelection() }
        check("the ends stay after delete", strokes().size == 2, "strokes=${strokes().size}")
        onEdt { e.undo(); e.undo() }

        log("== tape and stickers")
        onEdt { e.tools.tool = Tool.Tape }
        val (tl, tt) = at(0.3f, 0.5f)
        val (tr, tb) = at(0.6f, 0.55f)
        injectPenPath(listOf(tl to tt, tr to tb))
        Thread.sleep(400)
        val tape = elements().firstOrNull()
        check("pen drag lays tape", tape?.type == ElementKind.Tape, "elements=${elements()}")
        val (mx, my) = at(0.45f, 0.525f)
        injectPenPath(listOf(mx to my))
        Thread.sleep(400)
        check("pen tap lifts the tape", tape != null && onEdt { tape.id in e.revealed })
        onEdt { e.tools.tool = Tool.Sticker }
        val (sx, sy) = at(0.5f, 0.7f)
        mouseStroke(sx, sy, sx, sy)
        Thread.sleep(400)
        check("mouse click places a sticker", elements().any { it.type == ElementKind.Sticker }, "elements=${elements().map { it.kind }}")
        shot("12-tape-sticker")

        log("== hold to snap a line")
        onEdt { e.tools.tool = Tool.Pen; e.tools.snapShapes = true }
        val (wx0, wy) = at(0.3f, 0.85f)
        val (wx1, _) = at(0.7f, 0.85f)
        val wobble = (0..10).map { k -> wx0 + (wx1 - wx0) * k / 10 to wy + if (k % 2 == 0) 6 else -6 }
        injectPenPath(wobble, holdMs = 700)
        Thread.sleep(500)
        val line = elements().lastOrNull { it.type == ElementKind.Shape }
        check("held stroke snaps to an editable line", onEdt { e.lastSnap } == SnapShape.Line && line?.shape == "line", "snap=${onEdt { e.lastSnap }}, shape=${line?.shape}")
        shot("13-snapped-line")
        onEdt { app.closeNotebook() }
    }

    private fun AppSelfTest.mousePath(points: List<Pair<Int, Int>>) {
        val robot = java.awt.Robot()
        robot.mouseMove(points[0].first, points[0].second)
        Thread.sleep(60)
        robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
        for (k in 1 until points.size) {
            val (ax, ay) = points[k - 1]
            val (bx, by) = points[k]
            for (i in 1..12) { robot.mouseMove(ax + (bx - ax) * i / 12, ay + (by - ay) * i / 12); Thread.sleep(10) }
        }
        robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
        Thread.sleep(60)
    }

    private fun AppSelfTest.settings() {
        waitFor("library") { app.screen == Screen.Library }
        onEdt { app.openSettings() }
        check("settings open", waitFor("settings") { app.screen == Screen.Settings })
        Thread.sleep(600)
        shot("10-settings")
        onEdt { app.back() }
    }

    private fun near(a: Float, b: Float) = abs(a - b) < 0.5f

    private fun AppSelfTest.await(job: Job, what: String) {
        runBlocking { withTimeout(30_000) { job.join() } }
        log("$what: ${onEdt { app.message } ?: "done"}")
    }

    /** Pen strokes must keep their pressure after the window's native canvas changes state. */
    private fun AppSelfTest.windowChanges() {
        val frame = window as java.awt.Frame
        val id = onEdt { app.library.notebooks.first().id }
        onEdt { app.openNotebook(id) }
        waitFor("editor") { app.editor != null }
        val before = AwtPenHost.currentHwnd(window)
        for ((label, state) in listOf("maximised" to java.awt.Frame.MAXIMIZED_BOTH, "minimised" to java.awt.Frame.ICONIFIED, "restored" to java.awt.Frame.NORMAL)) {
            onEdt { frame.extendedState = state }
            Thread.sleep(2200) // the watchdog checks once a second
            if (state == java.awt.Frame.ICONIFIED) continue
            onEdt { frame.toFront() }
            Thread.sleep(400)
            val hwnd = AwtPenHost.currentHwnd(window)
            log("$label: canvas hwnd 0x${hwnd.toString(16)} (was 0x${before.toString(16)}), attached 0x${pen.attachedHwnd.toString(16)}")
            // The maximise bug: a notebook opened at the top must stay there, with no band above page 1.
            val offset = onEdt { app.editor!!.viewport.offsetY }
            check("no empty band above page 1 after the window was $label", offset <= 0.5f, "offsetY %.1f".format(offset))
            val n = strokeCount()
            val (x0, y) = at(0.35f, 0.7f)
            val (x1, _) = at(0.6f, 0.7f)
            injectPenStroke(x0, y, x1, y, barrel = false)
            Thread.sleep(400)
            val p = onEdt { app.editor!!.let { e -> e.pages.flatMap { e.strokes(it.id) }.lastOrNull()?.points } }
            val spread = p?.let { (0 until it.size).maxOf { i -> it.pressure(i) } - (0 until it.size).minOf { i -> it.pressure(i) } } ?: 0f
            check("pen stroke with pressure after the window was $label", strokeCount() == n + 1 && spread > 0.5f,
                "strokes ${strokeCount() - n} new, pressure spread %.2f, ${pen.snapshot().lastStroke}".format(spread))
            onEdt { app.editor!!.undo() }
        }
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library }
    }

    private fun AppSelfTest.pdf() {
        val src = File(files.home, "selftest-input.pdf")
        samplePdf(src)
        actions.importPdfFrom(src)
        check("PDF notebook opens", waitFor("pdf editor", 15000) { app.editor?.state?.meta?.pdf != null && app.screen is Screen.Notebook })
        val pages = onEdt { app.editor!!.pages }
        check(
            "one page per PDF page, at the PDF's size (rotation applied)",
            pages.size == 2 && near(pages[0].width, 595.3f) && near(pages[0].height, 841.9f) &&
                near(pages[1].width, 841.9f) && near(pages[1].height, 595.3f) && pages.map { it.pdfPageIndex } == listOf(0, 1),
            pages.joinToString { "${it.width}x${it.height}#${it.pdfPageIndex}" },
        )
        check("PDF copied into the app folder", files.pdfFor(onEdt { app.editor!!.notebookId }).exists())
        Thread.sleep(1500) // let the page render
        val (x0, y) = at(0.3f, 0.5f)
        val (x1, _) = at(0.6f, 0.5f)
        injectPenStroke(x0, y, x1, y + 40, barrel = false)
        Thread.sleep(500)
        check("annotation stored on the PDF page", strokeCount() == 1, "strokes=${strokeCount()}")
        shot("6-pdf-annotated")
        val id = onEdt { app.editor!!.notebookId }
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library }
        Thread.sleep(1500)
        val cover = runBlocking { app.onStore { cover(id) } }
        check("library cover rendered with the PDF page", cover != null && cover.size > 2000, "cover ${cover?.size} bytes")
        shot("7-library-with-pdf")
    }

    private fun AppSelfTest.export() {
        val out = File(files.home, "exports").apply { mkdirs() }
        val nb = onEdt { app.library.notebooks.first { it.title == "selftest-input" } }

        val pdf = File(out, "annotated.pdf")
        await(actions.exportTo(nb.id, nb.title, ExportFormat.Pdf, pdf), "PDF export")
        PdfFiles.open(pdf).use { doc ->
            val sizes = doc.pages.map { PdfFiles.size(it) }
            check("exported PDF has both pages at their sizes", sizes.size == 2 && near(sizes[1].width, 841.9f), sizes.toString())
            // Vertical (rotated) text comes out one glyph per line, so compare without whitespace.
            val text = PDFTextStripper().getText(doc).filterNot { it.isWhitespace() }
            check("the original PDF's text is still text (vector, not an image)",
                "Self-testPDF,pagerotation0" in text && "Self-testPDF,pagerotation90" in text, text.take(80))
            ImageIO.write(PdfFiles.render(doc, org.apache.pdfbox.rendering.PDFRenderer(doc), 0, 900), "png", File(AppSelfTest.outDir(), "selftest-export-p1.png"))
            ImageIO.write(PdfFiles.render(doc, org.apache.pdfbox.rendering.PDFRenderer(doc), 1, 900), "png", File(AppSelfTest.outDir(), "selftest-export-p2.png"))
        }

        val pngDir = File(out, "png")
        await(actions.exportTo(nb.id, nb.title, ExportFormat.Png, pngDir), "PNG export")
        val pngs = pngDir.listFiles()!!.filter { it.name.endsWith(".png") }.sortedBy { it.name }
        check("one PNG per page", pngs.map { it.name } == listOf("selftest-input-p001.png", "selftest-input-p002.png"), pngs.map { it.name }.toString())
        pngs.firstOrNull()?.copyTo(File(AppSelfTest.outDir(), "selftest-export-png-p1.png"), overwrite = true)

        val anote = File(out, "annotated.anote")
        await(actions.exportTo(nb.id, nb.title, ExportFormat.Notebook, anote), "notebook export")
        check("notebook file written", anote.length() > 1000)
        await(actions.importNotebookFileFrom(anote), "notebook import")
        check("importing an existing notebook makes a copy that opens",
            waitFor("copy opens") { app.editor?.title == "selftest-input (copy)" })
        check("the copy has the annotation and its PDF", strokeCount() == 1 && files.pdfFor(onEdt { app.editor!!.notebookId }).exists())
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library }
    }

    /** A control of the window or a dialog over it, by its exact accessible name or description. */
    private fun AppSelfTest.control(label: String): java.awt.Rectangle? = onEdt {
        fun walk(node: javax.accessibility.Accessible?): java.awt.Rectangle? {
            val context = node?.accessibleContext ?: return null
            if (context.accessibleName == label || context.accessibleDescription == label) {
                val component = context.accessibleComponent
                val at = runCatching { component?.locationOnScreen }.getOrNull()
                val size = component?.size
                if (at != null && size != null && size.width > 0 && size.height > 0) return java.awt.Rectangle(at, size)
            }
            for (i in 0 until context.accessibleChildrenCount) walk(context.getAccessibleChild(i))?.let { return it }
            return null
        }
        walk(window as javax.accessibility.Accessible)
    }

    private fun AppSelfTest.shows(label: String, timeoutMs: Long = 8000): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (control(label) == null) {
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(100)
        }
        return true
    }

    /** A real mouse click on the control [label]; fails the step when it is not on screen. */
    private fun AppSelfTest.click(label: String) {
        kotlin.check(shows(label)) { "no control '$label' on screen" }
        Thread.sleep(300) // a dialog that just opened is still moving into place
        val r = control(label)!!
        val x = r.centerX.toInt()
        val y = r.centerY.toInt()
        kotlin.check(onEdt { window.bounds }.contains(x, y)) { "control '$label' is outside the window: $r" }
        val robot = java.awt.Robot()
        robot.mouseMove(x, y)
        Thread.sleep(120)
        robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
        robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
        Thread.sleep(400)
    }

    private fun AppSelfTest.backup() {
        val zip = File(files.home, "exports/backup.zip")
        val before = onEdt { app.library.notebooks.size }
        await(actions.backupTo(zip), "backup")
        check("backup written", zip.length() > 1000)
        // A notebook whose title is its own, so the dialog's choices name it. The PDF one when there is one.
        val victim = onEdt {
            val books = app.library.notebooks
            val unique = books.filter { book -> books.count { it.title == book.title } == 1 }
            unique.firstOrNull { it.title == "selftest-input" } ?: unique.first()
        }
        val hadPdf = files.pdfFor(victim.id).exists()
        fun trashIds() = runBlocking { app.onStore { trashed() } }.map { it.id }
        fun listed() = onEdt { app.library.notebooks.map { it.id } }
        fun preview() {
            await(actions.previewRestore(zip), "restore preview")
            kotlin.check(shows("Cancel")) { "the restore preview did not open" }
        }
        fun finished(start: String) = waitFor("'$start' message") { app.message?.startsWith(start) == true }
        val skip = "Skip: ${victim.title}"
        val fromTrash = "Restore from Trash: ${victim.title}"
        val replaceTrash = "Replace Trash copy: ${victim.title}"

        onEdt { app.library.delete(victim.id) }
        waitFor("deleted") { app.library.notebooks.size == before - 1 }
        onEdt { app.openSettings() }
        waitFor("settings") { app.screen == Screen.Settings }

        preview()
        check("the preview offers all three choices for the notebook in Trash",
            shows(skip) && shows(fromTrash) && shows(replaceTrash))
        shot("11-restore-preview")
        // Defaults keep everything, so Restore has nothing to do and stays disabled.
        click("Restore 0")
        check("by default nothing can be restored over existing copies",
            shows("Cancel") && victim.id in trashIds() && listed().size == before - 1)
        click("Cancel")
        check("Cancel closes the preview and leaves Trash alone",
            !shows("Cancel", 500) && victim.id in trashIds() && listed().size == before - 1)

        preview()
        click(replaceTrash)
        click("Restore 1")
        check("replacing asks a second time", shows("Replace and restore") && victim.id in trashIds())
        click("Replace and restore")
        check("the replaced copy stays in Trash",
            finished("Restored 1 notebook") && victim.id in trashIds() && listed().size == before - 1,
            onEdt { app.message } ?: "no message")

        preview()
        click(skip)
        click(fromTrash)
        click("Restore 1")
        check("Restore from Trash brings it back to the library",
            finished("Moved 1 notebook") && waitFor("back") { app.library.notebooks.any { it.id == victim.id } } &&
                trashIds().isEmpty() && listed().size == before,
            onEdt { app.message } ?: "no message")

        // Delete forever, as the Trash screen does: now only the backup has it.
        onEdt { app.library.delete(victim.id) }
        waitFor("deleted") { app.library.notebooks.size == before - 1 }
        runBlocking { app.onStore { deleteNotebook(victim.id) } }
        onEdt { app.onNotebookDeleted(victim.id) }
        preview()
        check("a permanently deleted notebook is added without a choice",
            !shows(fromTrash, 500) && shows("Restore 1"))
        click("Restore 1")
        check("restore brings it back with the same ID and its PDF",
            finished("Restored 1 notebook") && waitFor("restored") { app.library.notebooks.size == before } &&
                victim.id in listed() && trashIds().isEmpty() && files.pdfFor(victim.id).exists() == hadPdf,
            "${listed().size} of $before")
        onEdt { app.back() }
        waitFor("library") { app.screen == Screen.Library }
    }

    private fun AppSelfTest.androidMade() {
        val fixtures = System.getenv("ANOTELLY_FIXTURES")?.let(::File)
        val f = fixtures?.let { File(it, "android-made.anote") }
        if (f == null || !f.exists()) {
            check("Android-made fixture available", false, "set ANOTELLY_FIXTURES")
            return
        }
        await(actions.importNotebookFileFrom(f), "import android-made.anote")
        check("Android-made notebook opens in the Windows app",
            waitFor("android notebook") { app.editor?.title == "Cross-platform notebook — Grüße ✓" })
        check("its pages and strokes are there", onEdt { app.editor!!.pages.size } == 3 && strokeCount() == 15, "strokes=${strokeCount()}")
        Thread.sleep(1500)
        shot("8-android-made")
        onEdt { app.editor!!.viewport.scrollToPage(2) }
        Thread.sleep(800)
        shot("9-android-made-page3")
        onEdt { app.closeNotebook() }
    }

    companion object {
        /** Two pages: A4 portrait with text, and an A4 page rotated 90° (shown landscape). */
        fun samplePdf(f: File) {
            PDDocument().use { doc ->
                val font = PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD)
                for (rot in listOf(0, 90)) {
                    val page = PDPage(PDRectangle.A4).apply { rotation = rot }
                    doc.addPage(page)
                    PDPageContentStream(doc, page).use { cs ->
                        cs.beginText()
                        cs.setFont(font, 28f)
                        cs.newLineAtOffset(60f, 760f)
                        cs.showText("Self-test PDF, page rotation $rot")
                        cs.endText()
                        cs.setLineWidth(2f)
                        cs.addRect(40f, 40f, 515f, 762f)
                        cs.stroke()
                    }
                }
                doc.save(f)
            }
        }
    }
}
