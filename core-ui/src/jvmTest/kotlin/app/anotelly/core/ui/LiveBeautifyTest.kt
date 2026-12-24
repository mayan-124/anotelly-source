package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Writing a line stroke by stroke, as the pen does it, with the reader the app ships. */
class LiveBeautifyTest {
    private val example = resourceBytes("reader-example.txt").decodeToString().trim().lines()
    private var clock = 1_790_000_000_000L
    /** The strokes of the example line; [gaps] tells after which stroke a word ends. */
    private val line = example[1].split(';').mapIndexed { i, s ->
        val b = StrokePoints.Builder(); for (p in s.split(' ')) { val v = p.split(','); b.add(v[0].toFloat(), v[1].toFloat(), .5f, timeMs = v[2].toInt()) }
        Stroke("s$i", BrushSpec("ballpoint", -16777216, 1.6f), b.build(), startMs = clock + i * 400L)
    }
    private suspend fun TestScope.editor(live: Boolean = true, care: LiveCare = LiveCare.Eager): Pair<AppState, EditorState> {
        val store = JvmStore.open(null) { clock }; val app = AppState(store, StandardTestDispatcher(testScheduler), this, { clock }, pointerName = "Mouse")
        app.settings.load(); app.handwriting.update(app.handwriting.config.copy(language = "en-US", live = live, liveCare = care))
        // Loading takes real time, more on a busy PC: it is not what is tested here.
        app.reader.get(); app.reader.get(model = ReaderModel.of(""))
        app.openNotebook(store.createNotebook("Live", template = Template.Blank)); advanceUntilIdle()
        val e = app.editor!!; e.live = LiveBeautify(app, e, StandardTestDispatcher(testScheduler)); return app to e
    }
    /** Lets everything run that does not need the pen to rest. */
    private fun TestScope.hurry(e: EditorState) {
        val end = System.nanoTime() + 30_000_000_000; var calm = 0
        // Until nothing is being read for a few looks in a row; the clock moves far less than the pen has to rest.
        repeat(400) { if (calm < 5) { advanceTimeBy(1); testScheduler.runCurrent(); while (e.live!!.busy && System.nanoTime() < end) { Thread.sleep(1); testScheduler.runCurrent() }; calm = if (e.live!!.busy) 0 else calm + 1 } }
    }
    /** Reading runs on real threads at first (loading the reader): wait for it as well as for the clock. */
    private fun TestScope.advanceUntilIdle() { repeat(60) { testScheduler.advanceUntilIdle(); Thread.sleep(4) } }
    private fun down(p: StrokePoints) = StrokePoints.Builder().apply { for (i in 0 until p.size) add(p.x(i), p.y(i) + 60f, .5f, timeMs = p.timeMs(i)) }.build()
    private fun EditorState.changed() = elements(pages[0].id).filter { it.type == ElementKind.InkText }.sortedBy { it.x }

    @Test fun aWordChangesWhenThePenGoesOnToTheNext() = runTest {
        val (_, e) = editor(); val p = e.pages[0].id
        // Three words and one stroke of the fourth.
        for (s in line) { e.addStroke(p, s); hurry(e); if (e.changed().size >= 3) break }
        val now = e.changed(); assertTrue(now.size >= 3, "${now.map { it.text }}")
        val written = e.strokes(p).map { it.id }; val covered = now.flatMap { it.strokeIds.orEmpty() }
        assertEquals(covered.size, covered.toSet().size, "no stroke is in two words"); assertTrue(written.last() !in covered, "the word being written is left alone")
        assertTrue(now.zipWithNext().all { (a, b) -> a.x + a.w <= b.x + 6f }, "words stand one after the other")
        // The pen rests: the last word changes too.
        testScheduler.advanceTimeBy(5000); advanceUntilIdle(); assertEquals(written.toSet(), e.changed().flatMap { it.strokeIds.orEmpty() }.toSet())
        coroutineContext.cancelChildren()
    }

    @Test fun aWordLeftAsInkIsOfferedAndChangesWhenPicked() = runTest {
        val (app, e) = editor(); val p = e.pages[0].id
        // No reading is sure enough for this, so every word stays ink.
        app.handwriting.update(app.handwriting.config.copy(liveCare = LiveCare.Careful))
        val random = kotlin.random.Random(7)
        // Shaky, as with a mouse: every point is pushed about.
        for (s in line) e.addStroke(p, s.copy(points = StrokePoints.Builder().apply { for (i in 0 until s.points.size) add(s.points.x(i) + (random.nextFloat() - .5f) * 3f, s.points.y(i) + (random.nextFloat() - .5f) * 3f, .5f, timeMs = s.points.timeMs(i)) }.build())); advanceUntilIdle(); testScheduler.advanceTimeBy(5000); advanceUntilIdle()
        val live = e.live!!; val left = live.unsureOn(p)
        assertTrue(left.isNotEmpty(), "changed: ${e.changed().map { it.text }}")
        val u = left.last(); val n = e.changed().size
        live.accept(u, u.readings.first()); advanceUntilIdle()
        assertEquals(n + 1, e.changed().size); assertTrue(live.unsureOn(p).none { it === u })
        e.undo(); assertEquals(n, e.changed().size)
        coroutineContext.cancelChildren()
    }

    /** Found by the user: written with a mouse, many words stayed ink. */
    @Test fun shakyWritingAsFromAMouseIsStillRead() = runTest {
        val (app, _) = editor(care = LiveCare.Normal); val reader = app.reader.get()
        val clean = reader.line(line, null, "").map { it.text }
        val random = kotlin.random.Random(1)
        val shaky = line.map { s -> s.copy(points = StrokePoints.Builder().apply { for (i in 0 until s.points.size) add(s.points.x(i) + (random.nextFloat() - .5f) * 4.5f, s.points.y(i) + (random.nextFloat() - .5f) * 4.5f, .5f, timeMs = s.points.timeMs(i)) }.build()) }
        val read = reader.line(shaky, null, "")
        assertTrue(read.count { it.text in clean } >= clean.size - 1 && read.count { it.text in clean && it.sure >= LiveCare.Normal.sure } >= clean.size - 3, "${read.map { it.text to it.sure }}")
        assertEquals(shaky.map { it.points }.toSet(), read.flatMap { w -> w.strokes.map { it.points } }.toSet(), "the words keep the ink as written")
        coroutineContext.cancelChildren()
    }

    @Test fun undoBringsTheInkBackForGood() = runTest {
        val (_, e) = editor(); val p = e.pages[0].id
        for (s in line) e.addStroke(p, s); advanceUntilIdle()
        val n = e.changed().size; assertTrue(n >= 1); val word = e.elements(p).last { it.type == ElementKind.InkText }; val ids = word.strokeIds!!
        while (e.state.element(p, word.id) != null) e.undo(); assertTrue(ids.all { id -> e.state.visibleStrokes(p).any { it.id == id } })
        e.redo(); assertNotNull(e.state.element(p, word.id)); e.undo(); advanceUntilIdle()
        // Writing on does not change that word again.
        for (s in line) e.addStroke(p, s.copy(id = "n" + s.id, points = down(s.points))); advanceUntilIdle()
        assertTrue(e.changed().any { w -> w.strokeIds!![0].startsWith("n") }, "the next line is changed as usual")
        assertTrue(e.changed().none { w -> w.strokeIds.orEmpty().any(ids::contains) })
        coroutineContext.cancelChildren()
    }

    @Test fun nothingHappensWhenOffOrWhileThePenDraws() = runTest {
        val (_, off) = editor(live = false); for (s in line) off.addStroke(off.pages[0].id, s); advanceUntilIdle(); assertTrue(off.changed().isEmpty()); coroutineContext.cancelChildren()
        val (_, e) = editor(); var down = true; e.penDown = { down }
        for (s in line.take(8)) e.addStroke(e.pages[0].id, s); hurry(e); assertTrue(e.changed().isEmpty(), "a word never changes under a stroke being drawn")
        down = false; advanceUntilIdle(); assertTrue(e.changed().isNotEmpty())
        coroutineContext.cancelChildren()
    }

    @Test fun highlighterAndDrawingsStay() = runTest {
        val (_, e) = editor(care = LiveCare.Normal); val p = e.pages[0].id
        e.addStroke(p, line[0].copy(brush = BrushSpec(BrushIds.HIGHLIGHTER, -256, 14f))); advanceUntilIdle(); assertTrue(e.changed().isEmpty())
        // A big zigzag is no word.
        val b = StrokePoints.Builder(); for (i in 0..60) b.add(60f + i * 7f, if (i % 12 < 6) 500f + i % 6 * 30f else 680f - i % 6 * 30f, .5f, timeMs = i * 8)
        e.addStroke(p, Stroke("zig", BrushSpec("ballpoint", 0, 2f), b.build(), startMs = clock)); advanceUntilIdle(); assertTrue(e.changed().none { "zig" in it.strokeIds.orEmpty() }, "${e.changed().map { it.text }}")
        coroutineContext.cancelChildren()
    }

    @Test fun correctingAWordTeachesIt() = runTest {
        val (app, e) = editor(); val p = e.pages[0].id; for (s in line) e.addStroke(p, s); advanceUntilIdle()
        val w = e.changed().first(); app.correctWord(e, p, w, "Zoomli"); advanceUntilIdle()
        assertEquals("Zoomli", e.state.element(p, w.id)!!.text); assertEquals(listOf("Zoomli"), app.handwriting.config.dictionary)
        app.correctWord(e, p, e.state.element(p, w.id)!!, "because"); advanceUntilIdle(); assertEquals(listOf("Zoomli"), app.handwriting.config.dictionary, "a known word is not added")
        e.inkBack(p, e.state.element(p, w.id)!!); assertNull(e.state.element(p, w.id))
        coroutineContext.cancelChildren()
    }

    @Test fun settingsAreKept() {
        val c = HandwritingConfig(live = true, liveCare = LiveCare.Careful, liveWait = 2500, liveNumbers = false, learn = false, font = BeautifyFont.Caveat); assertEquals(c, HandwritingConfig.decode(c.encode()))
        assertEquals(BeautifyFont.Bold, HandwritingConfig.decode("font=Bold").font); assertFalse(HandwritingConfig.decode("").live)
        for (f in BeautifyFont.entries) { assertTrue(f.canDisplay("The quick brown fox, 1234567890 (jumps)!?"), f.label); assertEquals(f, BeautifyFont.of(InkFont(f.family, f.style))); assertTrue(f.metrics.xHeight in 0.15f..0.6f, "${f.label} ${f.metrics.xHeight}") }
        assertEquals(BeautifyFont.entries.size, BeautifyFont.entries.map { it.id }.toSet().size)
    }

    @Test fun writingTeachesTheHandAndUndoTakesItBack() = runTest {
        val (app, e) = editor(); val p = e.pages[0].id; for (s in line) e.addStroke(p, s); advanceUntilIdle()
        val n = app.hand.memory.words.size; assertTrue(n >= 3, "sure words are remembered: $n"); assertTrue(app.hand.memory.words.none { it.taught })
        val w = e.changed().first(); app.correctWord(e, p, w, "Zoomli"); advanceUntilIdle()
        assertTrue(app.hand.memory.words.any { it.taught && it.text == "Zoomli" })
        e.inkBack(p, e.state.element(p, w.id)!!); e.addStroke(p, line[0].copy(id = "later", points = down(line[0].points))); advanceUntilIdle()
        assertTrue(app.hand.memory.words.none { it.text == "Zoomli" }, "taken back means unlearned")
        app.handwriting.update(app.handwriting.config.copy(adapt = false)); app.hand.forget(); app.hand.learn("word", line.take(3), true); assertTrue(app.hand.memory.words.isEmpty())
        assertEquals(false, HandwritingConfig.decode(app.handwriting.config.encode()).adapt); assertEquals("standard", HandwritingConfig.decode(HandwritingConfig(reader = "standard").encode()).reader)
        coroutineContext.cancelChildren()
    }
}
