package app.anotelly.windows.app

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Rect as PageRect
import app.anotelly.core.model.Template
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.Selection
import app.anotelly.core.ui.ShelfEdge
import app.anotelly.core.ui.addBookmark
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.ThemeMode
import app.anotelly.core.ui.PdfTab
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.canvas.CanvasProbe
import app.anotelly.core.ui.shell.ShellSheetPage
import app.anotelly.core.ui.addPage
import app.anotelly.core.ui.onPageTool
import app.anotelly.core.ui.requestBeautify
import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import javax.imageio.ImageIO

/**
 * UI audit capture (docs/ui-audit.md). Tooling only: it drives the real window from a script file
 * and saves a screenshot of the app window (never the desktop). Run with
 * `ANOTELLY_SELFTEST=1 ANOTELLY_SELFTEST_ONLY=uiaudit ANOTELLY_UIAUDIT_SCRIPT=<file>`.
 *
 * Script lines (blank lines and `#` comments ignored; x y are px in the saved screenshot, 0,0 = its top-left):
 * `size W H`, `shot name`, `click x y`, `rclick x y`, `move x y`, `key CTRL+SHIFT+H`, `type text`,
 * `wait ms`, `do <action>`. See [act] for the actions.
 */
class UiAuditSteps(private val app: AppState, private val files: AppFiles, private val actions: WindowsActions) {
    fun all(): List<Pair<String, AppSelfTest.() -> Unit>> = listOf("uiaudit capture from a script" to { run() })

    private fun AppSelfTest.run() {
        val path = System.getenv("ANOTELLY_UIAUDIT_SCRIPT") ?: run { log("no ANOTELLY_UIAUDIT_SCRIPT"); return }
        val outDir = File(System.getenv("ANOTELLY_UIAUDIT_OUT") ?: "ui-audit").also { it.mkdirs() }
        val robot = Robot()
        for (raw in File(path).readLines()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val p = line.split(Regex("\\s+"))
            val cmd = p[0]
            fun origin() = onEdt { window.locationOnScreen }
            fun xy(): Pair<Int, Int> = origin().let { o -> o.x + 8 + p[1].toInt() to o.y + p[2].toInt() }
            try {
                when (cmd) {
                    "size" -> { onEdt { window.setBounds(20, 20, p[1].toInt(), p[2].toInt()) }; Thread.sleep(900) }
                    "shot" -> {
                        Thread.sleep(500)
                        // Only the app window: Windows 11 adds a transparent 8 px resize border on the left, right and bottom.
                        val b = onEdt { window.bounds }
                        val img = robot.createScreenCapture(java.awt.Rectangle(b.x + 8, b.y, b.width - 16, b.height - 8))
                        File(outDir, "${p[1]}.png").also { it.parentFile.mkdirs() }.let { ImageIO.write(img, "png", it) }
                        log("shot ${p[1]} ${img.width}x${img.height}")
                    }
                    "strip" -> { // the two bars at the top only: shot name, cropped to the top 140 px
                        Thread.sleep(400)
                        val b = onEdt { window.bounds }
                        val img = robot.createScreenCapture(java.awt.Rectangle(b.x + 8, b.y, b.width - 16, 140))
                        File(outDir, "${p[1]}.png").also { it.parentFile.mkdirs() }.let { ImageIO.write(img, "png", it) }; log("strip ${p[1]}")
                    }
                    "move" -> { val (x, y) = xy(); robot.mouseMove(x, y); Thread.sleep(150) }
                    "click" -> { val (x, y) = xy(); robot.mouseMove(x, y); Thread.sleep(120); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(350) }
                    "rclick" -> { val (x, y) = xy(); robot.mouseMove(x, y); Thread.sleep(120); robot.mousePress(InputEvent.BUTTON3_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK); Thread.sleep(350) }
                    "key" -> {
                        if (!onEdt { window.isFocused }) { onEdt { window.toFront(); window.requestFocus() }; waitFor("focus", 3000) { window.isFocused } }
                        val codes = line.removePrefix("key").trim().split('+').map { keyCode(it) }
                        for (c in codes) robot.keyPress(c)
                        for (c in codes.reversed()) robot.keyRelease(c)
                        Thread.sleep(350)
                    }
                    "type" -> { for (ch in line.removePrefix("type").trim()) { val c = KeyEvent.getExtendedKeyCodeForChar(ch.code); robot.keyPress(c); robot.keyRelease(c); Thread.sleep(40) }; Thread.sleep(250) }
                    "hscroll" -> { // x y notches: shift + wheel, scrolls a horizontally scrolling row
                        val (x, y) = xy(); val n = line.split(Regex("\\s+"))[3].toInt()
                        robot.mouseMove(x, y); Thread.sleep(100); robot.keyPress(KeyEvent.VK_SHIFT); robot.mouseWheel(n); robot.keyRelease(KeyEvent.VK_SHIFT); Thread.sleep(400)
                    }
                    "wheel" -> { val (x, y) = xy(); robot.mouseMove(x, y); Thread.sleep(100); robot.mouseWheel(line.split(Regex("\\s+"))[3].toInt()); Thread.sleep(400) }
                    "wait" -> Thread.sleep(p[1].toLong())
                    "do" -> act(line.removePrefix("do").trim())
                    "dump", "drag", "mousedrag" -> act(line)
                    else -> log("unknown command: $line")
                }
            } catch (t: Throwable) { log("script error on '$line': $t") }
        }
    }

    /** Many short word-like strokes on the first page, added straight to the notebook. */
    private fun AppSelfTest.addInk(n: Int) {
        onEdt {
            val e = app.editor!!
            val page = e.pages[0]
            val width = e.viewport.layout.maxWidth
            val rnd = kotlin.random.Random(11)
            repeat(n) { k ->
                val x0 = width * (0.06f + 0.74f * rnd.nextFloat())
                val y0 = width * 1.3f * (0.04f + 0.9f * rnd.nextFloat())
                val b = StrokePoints.Builder()
                for (i in 0..60) b.add(x0 + i * 1.4f, y0 + 8f * kotlin.math.sin(i * 0.4f), 0.3f + 0.5f * kotlin.math.sin(i / 60f * 3.14f), timeMs = i * 4)
                val brush = if (k % 3 == 0) BrushIds.FOUNTAIN else BrushIds.BALLPOINT
                e.perform(listOf(Operation.AddStroke(page.id, Stroke("perf$k", BrushSpec(brush, 0xFF1B1B1F.toInt(), 2.4f), b.build()))))
            }
        }
        Thread.sleep(1500)
        log("ink $n strokes, ${strokeCount()} in the notebook")
    }

    /**
     * Timing for four seconds with the page scrolling (a redraw on every frame) and the mouse moving:
     * page redraw and frame gap from the canvas, input wait as the time a mouse event waits for the UI thread.
     */
    private fun AppSelfTest.measure(label: String) {
        val waits = ArrayList<Float>()
        val listener = java.awt.event.AWTEventListener { ev ->
            if (ev is java.awt.event.MouseEvent) waits.add((System.currentTimeMillis() - ev.`when`).toFloat())
        }
        var tick = 0
        val scroll = javax.swing.Timer(16) {
            val e = app.editor ?: return@Timer
            e.viewport.pan(0f, if ((tick / 30) % 2 == 0) -4f else 4f)
            e.requestRedraw()
            tick++
        }
        val robot = Robot()
        fun move(ms: Long) {
            val end = System.currentTimeMillis() + ms
            var k = 0
            while (System.currentTimeMillis() < end) {
                val (x, y) = at(0.45f + 0.1f * ((k % 20) / 20f), 0.75f)
                robot.mouseMove(x, y); k++; Thread.sleep(12)
            }
        }
        onEdt { java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(listener, java.awt.AWTEvent.MOUSE_MOTION_EVENT_MASK); scroll.start() }
        try {
            move(1000) // warm up
            onEdt { CanvasProbe.draws.clear(); waits.clear(); CanvasProbe.measuring = true }
            move(4000)
        } finally {
            onEdt { CanvasProbe.measuring = false; scroll.stop(); java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
        }
        val (draws, inputs) = onEdt { CanvasProbe.draws.toList() to waits.toList() }
        fun stats(v: List<Float>): String {
            if (v.isEmpty()) return "-"
            val s = v.sorted()
            return "%.1f / %.1f / %.1f".format(s.average(), s[((s.size - 1) * 0.95f).toInt()], s.last())
        }
        val gaps = draws.zipWithNext { a, b -> (b.first - a.first) / 1e6f }
        val row = "$label | redraw ${stats(draws.map { it.second })} | input wait ${stats(inputs)} | frame gap ${stats(gaps)} | ${draws.size} frames, ${inputs.size} events"
        log("perf $row")
        File(System.getenv("ANOTELLY_UIAUDIT_OUT") ?: "ui-audit", "perf.txt").appendText(row + "\n")
        Thread.sleep(300)
    }

    private fun keyCode(name: String): Int = when (name.uppercase()) {
        "CTRL" -> KeyEvent.VK_CONTROL; "SHIFT" -> KeyEvent.VK_SHIFT; "ALT" -> KeyEvent.VK_ALT
        "ESC" -> KeyEvent.VK_ESCAPE; "TAB" -> KeyEvent.VK_TAB; "ENTER" -> KeyEvent.VK_ENTER; "SPACE" -> KeyEvent.VK_SPACE
        "DEL" -> KeyEvent.VK_DELETE; "LEFT" -> KeyEvent.VK_LEFT; "RIGHT" -> KeyEvent.VK_RIGHT; "UP" -> KeyEvent.VK_UP; "DOWN" -> KeyEvent.VK_DOWN
        "HOME" -> KeyEvent.VK_HOME; "PGUP" -> KeyEvent.VK_PAGE_UP; "PGDN" -> KeyEvent.VK_PAGE_DOWN
        "EQUALS" -> KeyEvent.VK_EQUALS; "MINUS" -> KeyEvent.VK_MINUS
        else -> if (name.length == 1) KeyEvent.getExtendedKeyCodeForChar(name[0].lowercaseChar().code)
        else if (name.startsWith("F") && name.drop(1).toIntOrNull() != null) KeyEvent.VK_F1 + name.drop(1).toInt() - 1
        else error("key $name")
    }

    /** Named states, set straight on the app state (no mouse). */
    private fun AppSelfTest.act(a: String) {
        val w = a.split(' ')
        when (w[0]) {
            "library" -> { onEdt { if (app.editor != null) app.closeNotebook() else while (app.screen != Screen.Library && app.back()) {} }; waitFor("library") { app.screen == Screen.Library }; Thread.sleep(600) }
            "settings" -> { onEdt { app.openSettings() }; waitFor("settings") { app.screen == Screen.Settings }; Thread.sleep(600) }
            "notebook" -> {
                val title = w.drop(1).joinToString(" ").ifEmpty { "Audit notebook" }
                onEdt { app.library.createNotebook(title, Template.Lined, PageSize.A4) }
                waitFor("editor") { app.editor != null && app.screen is Screen.Notebook }; Thread.sleep(900)
            }
            "pdf" -> {
                val src = File(files.home, "audit-input.pdf"); SelfTestSteps.samplePdf(src); actions.importPdfFrom(src)
                waitFor("pdf editor", 15000) { app.editor?.state?.meta?.pdf != null && app.screen is Screen.Notebook }; Thread.sleep(2500)
            }
            "tool" -> onEdt { app.editor!!.tools.tool = Tool.valueOf(w[1]) }
            // The new shell (docs/features/desk-shell.md): switches and states set straight on the app state.
            "tips" -> { onEdt { if (w[1] == "show") { app.settings.showDeskTipsAgain(); app.shell.tipsOpen = true } else { app.settings.markDeskTipsSeen(); app.shell.tipsOpen = false } }; Thread.sleep(700) }
            "sidepanel" -> { onEdt { app.settings.updateSidePanelOpen(w[1] == "on"); w.getOrNull(2)?.let { app.settings.updateSidePanelTab(it) } }; Thread.sleep(900) }
            "shelf" -> { onEdt { app.settings.updateShelfEdge(ShelfEdge.fromId(w[1])!!) }; Thread.sleep(700) }
            "bookmark" -> { onEdt { val e = app.editor!!; e.addBookmark(e.pages[w[1].toInt() - 1].id, w.drop(2).joinToString(" ")) }; Thread.sleep(500) }
            "lefthanded" -> { onEdt { app.settings.updateLeftHanded(w[1] == "on") }; Thread.sleep(700) }
            "sheet" -> {
                onEdt {
                    val sh = app.shell
                    when (w[1]) {
                        "allpens" -> sh.openSheet(ShellSheetPage.AllPens)
                        "edit" -> sh.openSheet(ShellSheetPage.EditBrush(w.getOrNull(2) ?: BrushIds.STAMP_CHALK))
                        "options" -> sh.openSheet(ShellSheetPage.PenOptions(app.editor!!.tools.penBrushId))
                        "colour" -> sh.openSheet(ShellSheetPage.Colour)
                        else -> sh.closeSheet()
                    }
                }
                Thread.sleep(900)
            }
            "popover" -> { onEdt { app.shell.popover = w.getOrNull(1)?.takeIf { it != "none" } }; Thread.sleep(700) }
            "menu" -> { onEdt { when (w[1]) { "more" -> app.shell.moreOpen = true; "page" -> app.shell.pageMenuOpen = true; "zoom" -> app.shell.zoomMenuOpen = true; else -> app.shell.closeMenus() } }; Thread.sleep(700) }
            "focusmode" -> { onEdt { app.focus.quiet = w[1] == "on" }; Thread.sleep(700) }
            "pen" -> onEdt { app.editor!!.tools.selectPen(w[1]) }
            "addpage" -> onEdt { val e = app.editor!!; e.viewport.animateToPage(e.addPage(e.viewport.currentPage)) }
            "scribble" -> { // some ink: a wavy word-like line, a long line and a box
                fun pts(y: Float) = (0..24).map { k -> at(0.30f + 0.016f * k, y + (if (k % 2 == 0) 0.012f else -0.012f)) }
                injectPenPath(pts(0.20f)); injectPenPath(pts(0.28f))
                val (x0, y0) = at(0.30f, 0.38f); val (x1, y1) = at(0.55f, 0.50f)
                injectPenPath(listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1, x0 to y0 + 3))
                Thread.sleep(400)
            }
            "lasso" -> { // lasso the first scribble line
                onEdt { app.editor!!.tools.tool = Tool.Lasso }
                val (l, t) = at(0.27f, 0.14f); val (r, b) = at(0.74f, 0.24f)
                injectPenPath(listOf(l to t, r to t, r to b, l to b, l to t + 2)); Thread.sleep(500)
            }
            "drag" -> { // pen drag between window fractions: fx0 fy0 fx1 fy1 [more pairs...]
                val v = w.drop(1).map { it.toFloat() }
                injectPenPath(v.chunked(2).map { (fx, fy) -> at(fx, fy) }); Thread.sleep(500)
            }
            "mousedrag" -> {
                val v = w.drop(1).map { it.toFloat() }
                val (x0, y0) = at(v[0], v[1]); val (x1, y1) = at(v[2], v[3]); mouseStroke(x0, y0, x1, y1); Thread.sleep(500)
            }
            "dump" -> { // every accessible control in the window: role, name, size, focusable, to a text file
                val f = File(System.getenv("ANOTELLY_UIAUDIT_OUT") ?: "ui-audit", "${w[1]}.txt").also { it.parentFile.mkdirs() }
                val sb = StringBuilder()
                val origin = onEdt { window.locationOnScreen }
                fun walk(c: javax.accessibility.Accessible?, depth: Int) {
                    val ac = c?.accessibleContext ?: return
                    val comp = ac.accessibleComponent
                    val b = runCatching { comp?.bounds }.getOrNull()
                    val loc = runCatching { comp?.locationOnScreen }.getOrNull()
                    val st = ac.accessibleStateSet.toString()
                    val x = loc?.let { it.x - origin.x - 8 }; val y = loc?.let { it.y - origin.y }
                    sb.appendLine("${"  ".repeat(depth)}${ac.accessibleRole} | ${ac.accessibleName ?: ""} | ${ac.accessibleDescription ?: ""} | at $x,$y size ${b?.width}x${b?.height} | $st")
                    for (i in 0 until ac.accessibleChildrenCount) walk(ac.getAccessibleChild(i), depth + 1)
                }
                onEdt { walk(window, 0) }
                f.writeText(sb.toString()); log("dump ${w[1]}: ${sb.lines().size} lines")
            }
            "ink" -> addInk(w[1].toInt())
            "select" -> onEdt { // ink, shape, text or none on the first page
                val e = app.editor!!
                val page = e.pages[0].id
                val ids = e.elements(page).filter { it.kind == w[1] }.map { it.id }.toSet()
                e.selection = when (w[1]) {
                    "none" -> null
                    "ink" -> Selection(page, e.strokes(page).map { it.id }.toSet(), emptySet())
                    else -> Selection(page, emptySet(), ids)
                }
            }
            "bar" -> { onEdt { app.shell.barPanel = w.getOrNull(1)?.takeIf { it != "none" } }; Thread.sleep(500) }
            "edittext" -> { // opens the first text box of the first page, as a tap on it would
                onEdt {
                    val e = app.editor!!
                    val page = e.pages[0].id
                    val t = e.elements(page).first { it.kind == "text" }
                    e.tools.tool = Tool.Text
                    e.onPageTool(Tool.Text, page, PageRect(t.x + 2, t.y + 2, t.x + 2, t.y + 2), true, t.x + 2, t.y + 2)
                }
                Thread.sleep(800)
            }
            "texts" -> onEdt { // what the first page's text boxes hold, for checking the keyboard
                val e = app.editor!!
                log("texts: " + e.elements(e.pages[0].id).filter { it.kind == "text" }.joinToString(" / ") { "'${it.text}' bold=${it.bold == true} italic=${it.italic == true} underline=${it.underline == true}" } + " | open=${e.textDraft != null} tool=${e.tools.tool}")
            }
            "perf" -> measure(a.removePrefix("perf").trim())
            "beautify" -> { onEdt { app.editor!!.requestBeautify() }; Thread.sleep(1500) }
            "flag" -> onEdt {
                val ed = app.editor
                when (w[1]) {
                    "pagesOpen" -> ed!!.pagesOpen = w[2].toBoolean()
                    "cardsOpen" -> ed!!.cardsOpen = w[2].toBoolean()
                    "historyOpen" -> ed!!.historyOpen = w[2].toBoolean()
                    "recallOpen" -> ed!!.recallOpen = w[2].toBoolean()
                    "colorPickerOpen" -> ed!!.colorPickerOpen = w[2].toBoolean()
                    "goToPageOpen" -> ed!!.goToPageOpen = w[2].toBoolean()
                    "widthMenuOpen" -> ed!!.widthMenuOpen = w[2].toBoolean()
                    "penSettingsFor" -> ed!!.penSettingsFor = w[2].takeIf { it != "null" }
                    "pdfPanel" -> ed!!.pdfPanel = w[2].takeIf { it != "null" }?.let { PdfTab.valueOf(it) }
                    "theme" -> app.settings.updateTheme(ThemeMode.valueOf(w[2]))
                    "sendToPage" -> ed!!.sendToPage = w[2].toBoolean()
                    "exportOpen" -> app.shell.exportOpen = w[2].toBoolean()
                    "timerOpen" -> app.shell.timerOpen = w[2].toBoolean()
                    "quiet" -> app.focus.quiet = w[2].toBoolean()
                    "fingerDraws" -> app.fingerDraws = w[2].toBoolean()
                    else -> log("unknown flag ${w[1]}")
                }
            }
            else -> log("unknown action: $a")
        }
        Thread.sleep(400)
    }
}
