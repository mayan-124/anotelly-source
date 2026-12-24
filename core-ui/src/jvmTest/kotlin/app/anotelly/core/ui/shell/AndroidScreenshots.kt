package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Android's screens with made-up content, at phone and tablet sizes. Pictures are written only when ANOTELLY_SHOTS is set. */
class AndroidScreenshots {
    @BeforeTest fun plain() { app.anotelly.core.ui.design.Words.plain = true }
    @AfterTest fun back() { DeskTheme.current = DeskTheme.Desk; app.anotelly.core.ui.design.Words.plain = false }

    private val actions = PlatformActions(importPdf = {}, importNotebookFile = {}, export = { _, _, _ -> }, backupAll = {}, pickImage = {})

    private suspend fun TestScope.shot(app: AppState, name: String, w: Int, h: Int, dark: Boolean = false, setUp: () -> Unit = {}, content: @Composable () -> Unit) {
        val scale = if (System.getenv("ANOTELLY_SHOTS").isNullOrBlank()) 1f else 2f
        val scene = ImageComposeScene((w * scale).toInt(), (h * scale).toInt(), Density(scale), Dispatchers.Unconfined) {
            AnotellyTheme(dark = dark, textScale = app.settings.textSize, strong = app.settings.strongContrast) { CompositionLocalProvider(LocalAndroidUi provides true, content = content) }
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

    @Composable
    private fun Writing(r: PanelRig) {
        val e = r.editor
        CompositionLocalProvider(LocalEditorLayers provides e) {
            NotebookShell(r.app, e, actions, androidx.compose.ui.Modifier) { m ->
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
        }
    }

    private fun PanelRig.words() {
        fun text(id: String, y: Float, t: String, preset: TextPreset, h: Float) =
            Operation.PutElement(page, preset.on(PageElement(id, ElementKind.Text.id, 60f, y, 420f, h, text = t, color = 0xFF1F2328.toInt())))
        editor.perform(listOf(text("t", 50f, "Photosynthesis", TextPreset.Title, 38f), text("h", 110f, "What a plant needs", TextPreset.Heading, 28f), text("b", 146f, "Light\nWater\nCarbon dioxide", TextPreset.Body, 70f)))
    }

    private val sizes = listOf(Triple("phone", 390, 844), Triple("phone-land", 844, 390), Triple("tablet", 800, 1232), Triple("tablet-land", 1280, 752))

    @Test
    fun theWritingScreenDraws() = runTest {
        val r = panelRig("Finger"); r.words()
        val shots = !System.getenv("ANOTELLY_SHOTS").isNullOrBlank()
        for ((n, w, h) in if (shots) sizes else sizes.take(1)) {
            shot(r.app, "write-$n", w, h) { Writing(r) }
            if (!shots) continue
            shot(r.app, "write-$n-more", w, h, setUp = { r.shell.openMore() }) { Writing(r) }; r.shell.closeMenus()
            shot(r.app, "write-$n-insert", w, h, setUp = { r.shell.popover = "insert" }) { Writing(r) }; r.shell.popover = null
            shot(r.app, "write-$n-pen", w, h, setUp = { r.shell.popover = "pen" }) { Writing(r) }; r.shell.popover = null
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theLibraryAndSettingsDraw() = runTest {
        val r = panelRig("Finger"); val app = r.app
        for (t in listOf("Biology", "History notes", "Physics", "Shopping", "Sketches")) r.store.createNotebook(t, pageCount = 3)
        r.store.createFolder("School")
        app.library.refresh(); advanceUntilIdle()
        val shots = !System.getenv("ANOTELLY_SHOTS").isNullOrBlank()
        for ((n, w, h) in if (shots) sizes else sizes.take(1)) {
            shot(app, "home-$n", w, h) { LibraryScreen(app, actions) }
            if (shots) shot(app, "settings-$n", w, h) { SettingsScreen(app, actions, "1.0", onPenTest = null) }
        }
        coroutineContext.cancelChildren()
    }
}
