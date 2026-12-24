package app.anotelly.core.ui.ai

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.*
import app.anotelly.core.ui.*
import app.anotelly.core.ui.shell.FloatingLayout
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.*
import kotlin.test.*

class AiStateTest {
    private class Net(var answer: List<String>, var hang: Boolean = false) : LineHttp {
        val asked = ArrayList<String>()
        override suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit) { asked += body.orEmpty(); answer.forEach(onLine); if (hang) awaitCancellation() }
    }
    private object Box : SecretBox { override fun seal(data: ByteArray) = data.reversedArray(); override fun open(data: ByteArray) = data.reversedArray() }
    private fun words(t: String) = listOf("""data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":${kotlinx.serialization.json.JsonPrimitive(t)}}}""", """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""")
    private fun TestScope.settle() = repeat(30) { advanceUntilIdle(); Thread.sleep(3) }

    private suspend fun TestScope.open(net: Net, store: JvmStoreBox = JvmStoreBox()): Pair<AppState, EditorState> {
        val app = AppState(store.store, StandardTestDispatcher(testScheduler), this, { 1_790_000_000_000L }); app.ai.net = net; app.ai.box = Box; app.settings.load()
        app.openNotebook(store.store.createNotebook("Biology", template = Template.Blank)); settle(); app.ai.open(app.editor!!.notebookId); settle(); return app to app.editor!!
    }
    private class JvmStoreBox { val store = JvmStore.open(null) { 1_790_000_000_000L } }
    private fun EditorState.type(t: String, page: String = pages[0].id) = perform(listOf(Operation.PutElement(page, PageElement(newId(), ElementKind.Text.id, 40f, 40f, 300f, 30f, text = t, fontSize = 12f))))

    @Test fun aQuestionTakesTheChosenNotesAlongAndTheAnswerIsKept() = runTest {
        val box = JvmStoreBox(); val net = Net(words("A cell is **alive**.")); val (app, e) = open(net, box); val ai = app.ai
        assertFalse(ai.ready); ai.updateKey("sk-top-secret"); assertTrue(ai.ready); e.type("Cells are alive")
        ai.task(e, AiTask.Explain); settle()
        assertEquals(listOf("Explain simply", "A cell is alive."), ai.lines.map { AiStudy.plain(it.text) }); assertTrue("Cells are alive" in net.asked[0]); assertEquals("Page 1", ai.lines[0].about); assertFalse(ai.busy)
        ai.scope = AiScope.Nothing; ai.ask(e, "Why?"); settle(); assertTrue("Cells are alive" in net.asked[1], "the talk so far goes along"); assertEquals(4, ai.lines.size)
        val saved = app.onStore { listOf(getSetting(AiState.KEY), getSetting(AiState.CHAT + e.notebookId)) }; assertFalse(saved.any { "sk-top-secret" in it.orEmpty() }, "the key is never stored in clear"); assertTrue("alive" in saved[1]!!)
        coroutineContext.cancelChildren()
    }

    @Test fun nothingIsAskedWithoutNotesAndStopStops() = runTest {
        val net = Net(words("x")); val (app, e) = open(net); val ai = app.ai; ai.updateKey("k")
        ai.task(e, AiTask.Summary); settle(); assertTrue(net.asked.isEmpty()); assertNotNull(ai.trouble); assertTrue(ai.lines.isEmpty())
        e.type("Water"); net.hang = true; net.answer = words("Wa").take(1); ai.ask(e, "Go"); settle(); assertTrue(ai.busy); ai.stop(); settle(); assertFalse(ai.busy); assertEquals("Wa", ai.lines.last().text)
        net.hang = false; net.answer = words("Water is wet"); ai.retry(); settle(); assertEquals(listOf("Go", "Water is wet"), ai.lines.map { it.text })
        // A key belongs to its address.
        ai.use(AiService.Other); ai.updateKey("k2"); assertTrue(ai.hasKey()); ai.updateAddress("https://other.example/v1"); assertFalse(ai.hasKey())
        coroutineContext.cancelChildren()
    }

    @Test fun quizAndFlashcardsBecomeRealOnes() = runTest {
        val net = Net(words("""{"questions":[{"question":"Q1","options":["a","b"],"right":1,"why":"w"},{"question":"Q2","options":["a","b"],"right":0,"why":""}]}""")); val (app, e) = open(net); val ai = app.ai; ai.updateKey("k"); e.type("Notes")
        ai.task(e, AiTask.Quiz); settle(); val g = ai.game!!; g.pick(0); g.pick(1); g.next(); g.pick(0); g.next(); assertTrue(g.done); assertEquals(1, g.right); assertEquals(listOf("Q1"), g.wrong.map { it.question })
        net.answer = words("""{"cards":[{"front":"Capital of France?","back":"Paris"}]}"""); ai.task(e, AiTask.Cards); settle(); assertEquals(1, ai.cards!!.size)
        val before = e.pages.size; val many = List(40) { CardText("Question $it ".repeat(6), "Answer $it ".repeat(9)) }; val n = e.putCards(many); assertTrue(n >= 2); assertEquals(before + n, e.pages.size); assertEquals(40, e.state.cards.size)
        for (c in e.state.cards) { val p = e.state.page(c.front.pageId)!!; assertEquals(c.front.pageId, c.back.pageId); assertTrue(c.back.x + c.back.w <= p.width && c.back.y + c.back.h <= p.height) }
        e.undo(); assertEquals(before, e.pages.size); assertTrue(e.state.cards.isEmpty(), "one undo takes them all back")
        e.viewport.setViewSize(800f, 600f); assertTrue(e.putText("An answer\nof two lines")); e.undo()
        coroutineContext.cancelChildren()
    }

    @Test fun onlyWebPagesOpen() {
        assertEquals("https://ncert.nic.in/a", WebState.address("ncert.nic.in/a")); assertEquals("https://x.org", WebState.address(" https://x.org ")); assertEquals("https://www.google.com/search?q=what%20is%20%C3%A9", WebState.address("what is é"))
        for (bad in listOf("javascript:alert(1)", "file:///C:/x", "data:text/html,x", "intent://x", "")) assertNull(WebState.address(bad), bad)
        assertNull(WebState.safe("https://a b.com")); assertNull(WebState.safe("ms-settings:x")); val l = listOf(WebSite("A\tb", "https://a.org")); assertEquals("https://a.org", WebState.decode(WebState.encode(l))[0].url); assertTrue(WebState.decode("file:///x\tName").isEmpty())
        assertTrue(WebState.shelves.flatMap { it.sites }.all { WebState.safe(it.url) != null })
    }

    @Test fun theBarsFitEveryWindow() {
        for (w in listOf(360f, 480f, 719f, 720f, 900f, 1280f, 1920f, 2560f)) for ((a, t) in listOf(400f to 700f, 560f to 900f, 200f to 300f)) { val f = FloatingLayout.of(w, a, t); assertTrue(f.actions > 0 && f.tools > 0); if (!f.split) assertTrue(f.actions + f.tools <= w - 3 * FloatingLayout.MARGIN + 0.01f, "$w $a $t $f"); assertEquals(w < 900f, f.split) }
        val v = Viewport(); v.setLayout(listOf(PageInfo(id = "a", template = Template.Blank, width = 595f, height = 842f), PageInfo(id = "b", template = Template.Blank, width = 595f, height = 842f))); v.setViewSize(1200f, 800f); v.topCover = 68f
        assertTrue(v.pageOriginY(0) >= 68f, "the first page starts below the bars"); v.scrollToPage(1); assertTrue(v.pageOriginY(1) >= 68f); v.fitPage(0, animated = false); assertTrue(v.pageOriginY(0) >= 60f && v.pageOriginY(0) + 842f * v.scale <= 801f); v.topCover = 0f; assertTrue(v.offsetY <= 800f * .3f)
        // The app tells the cover before the page area has a size: the first look must be right as well, and after the window changed.
        val w = Viewport(); w.topCover = 68f; w.setLayout(listOf(PageInfo(id = "a", template = Template.Blank, width = 595f, height = 842f))); w.setViewSize(1344f, 861f); assertTrue(w.pageOriginY(0) >= 68f, "${w.pageOriginY(0)}"); w.setViewSize(900f, 700f); assertTrue(w.pageOriginY(0) in 68f..110f, "${w.pageOriginY(0)}")
        val plain = Viewport(); plain.setLayout(listOf(PageInfo(id = "a", template = Template.Blank, width = 595f, height = 842f))); plain.setViewSize(1344f, 861f); assertEquals(0f, plain.offsetY)
    }
}
