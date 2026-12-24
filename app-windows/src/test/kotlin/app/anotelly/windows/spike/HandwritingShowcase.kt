package app.anotelly.windows.spike

import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.recognition.HandwritingReader
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.ReadingOptions
import app.anotelly.core.ink.recognition.TypesetOptions
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.union
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.core.ui.BeautifyFont
import app.anotelly.core.ui.ReviewedWord
import app.anotelly.core.ui.typesetWords
import app.anotelly.windows.export.PageImages
import app.anotelly.windows.recognition.WindowsRecognizer
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Before/after pictures from a real notebook, through the same code as the app. Runs only when
 * `ANOTELLY_REAL_INK` names an .anote file and `ANOTELLY_SHOWCASE_OUT` a folder.
 * `ANOTELLY_SKIP_ABOVE` leaves out ink above that page height.
 */
class HandwritingShowcase {
    @Test
    fun render() = runBlocking {
        val input = System.getenv("ANOTELLY_REAL_INK") ?: return@runBlocking
        val out = File(System.getenv("ANOTELLY_SHOWCASE_OUT") ?: return@runBlocking).apply { mkdirs() }
        val skipAbove = System.getenv("ANOTELLY_SKIP_ABOVE")?.toFloat() ?: 0f
        val contents = File(input).inputStream().use { NotebookArchive.read(it) }
        // Older strokes have no start time: estimate it from when each was added to the log.
        val added = contents.log.mapNotNull { e -> (e.op as? Operation.AddStroke)?.let { it.stroke.id to e.timestampMs } }.toMap()
        val page = contents.state.pages.first { contents.state.strokes(it.id).isNotEmpty() }
        val raw = contents.state.strokes(page.id)
            .filter { it.brush.brushId != BrushIds.HIGHLIGHTER && it.points.bounds().top >= skipAbove }
            .filter { it.points.bounds().let { b -> b.width + b.height > 3f } }
        val timed = raw.map { s -> s.copy(startMs = added[s.id]?.minus(s.points.timeMs(s.points.size - 1)) ?: 0L) }
        val recognizer = WindowsRecognizer()
        for ((name, strokes) in listOf("times" to timed, "no-times" to raw)) {
            val lines = InkSegmenter.segment(strokes)
            val read = HandwritingReader.read(recognizer, lines, ReadingOptions("en-US"))
            println("== $name: " + read.joinToString(" / ") { l -> l.words.joinToString(" ") { "${it.text}(${it.word.strokes.size})" } })
            if (name != "times") continue
            val words = read.flatMap { it.words }.map { ReviewedWord(it.text.takeUnless { _ -> it.keepInk }, it.alternates) }
            for ((label, snap) in listOf("default" to 0.5f, "as-written" to 0f, "straight" to 1f)) {
                val converted = typesetWords(read, words, BeautifyFont.Regular, TypesetOptions(true, snap), "en-US", page.width)
                val covered = converted.flatMapTo(HashSet()) { it.element.strokeIds!! }
                val assets = converted.associate { it.asset.id to it.asset.bytes }
                val area = union(strokes.map { it.bounds() } + converted.map { it.element.bounds })!!.inflate(12f)
                val before = crop(page, strokes, emptyList(), emptyMap(), area)
                val after = crop(page, strokes.filter { it.id !in covered }, converted.map { it.element }, assets, area)
                val sheet = BufferedImage(before.width * 2 + 16, before.height, BufferedImage.TYPE_INT_RGB)
                val g = sheet.createGraphics()
                g.color = Color(120, 120, 120)
                g.fillRect(0, 0, sheet.width, sheet.height)
                g.drawImage(before, 0, 0, null)
                g.drawImage(after, before.width + 16, 0, null)
                g.dispose()
                ImageIO.write(sheet, "png", File(out, "real-$label.png"))
            }
        }
    }

    private fun crop(
        page: app.anotelly.core.model.PageInfo,
        strokes: List<Stroke>,
        elements: List<PageElement>,
        assets: Map<String, ByteArray>,
        area: app.anotelly.core.model.Rect,
    ): BufferedImage {
        val scale = 2f
        val full = PageImages.render(page.copy(template = app.anotelly.core.model.Template.Blank), strokes, (page.width * scale).toInt(), null, PressureCurve.Linear, elements = elements) { assets[it] }
        val x = (area.left * scale).toInt().coerceIn(0, full.width - 1)
        val y = (area.top * scale).toInt().coerceIn(0, full.height - 1)
        return full.getSubimage(x, y, (area.width * scale).toInt().coerceIn(1, full.width - x), (area.height * scale).toInt().coerceIn(1, full.height - y))
    }
}
