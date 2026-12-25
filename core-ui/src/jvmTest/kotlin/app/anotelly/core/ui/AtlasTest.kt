@file:OptIn(ExperimentalCoroutinesApi::class)

package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.ai.AiScope
import app.anotelly.core.ui.shell.showIn3D
import app.anotelly.core.ui.shell.toggleAtlas
import app.anotelly.core.ui.shell.toggleWeb
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.*

class AtlasTest {
    private class Box { val store = JvmStore.open(null) { 1_000L } }
    private suspend fun TestScope.open(store: Box = Box()): Pair<AppState, EditorState> {
        val app = AppState(store.store, StandardTestDispatcher(testScheduler), this, { 1_000L }); app.settings.load(); app.openNotebook(store.store.createNotebook("Biology", template = Template.Blank)); settle(); return app to app.editor!!
    }
    private fun TestScope.settle() = repeat(12) { advanceUntilIdle(); Thread.sleep(2) }
    private fun picture(w: Int = 300, h: Int = 200): String = ByteArrayOutputStream().also { ImageIO.write(java.awt.image.BufferedImage(w, h, 1), "png", it) }.toByteArray().let(Base64.getEncoder()::encodeToString)
    private val view = """{"id":"heart","v":[0.1,0.2,300,1,2,3],"ap":0.5,"cut":{"x":0,"y":-1,"z":0,"d":0.1}}"""

    @Test fun onlyTheAtlasOwnFilesCanBeRead() {
        assertTrue(AtlasFiles.read(AtlasFiles.HOME)!!.decodeToString().startsWith("<!doctype html>"))
        for (f in listOf("atlas.js", "atlas.css", "scene.js", "lib/three.module.js", "lib/three.core.js", "rooms/life.js", "models/heart.atm", "thumbs/brain.webp", "kit.js", "rooms/chemistry.js", "rooms/physics.js", "rooms/world.js", "rooms/tech.js", "thumbs/engine.webp")) assertNotNull(AtlasFiles.read("${AtlasFiles.ORIGIN}/$f?x=1"), f)
        for (f in listOf("../ink/models.txt", "lib/../../ink/models.txt", "ink/models.txt", "models/nothing.atm", "lib/", "%2e%2e/ink/words.txt", "models//heart.atm", "")) if (f.isNotEmpty()) assertNull(AtlasFiles.read("${AtlasFiles.ORIGIN}/$f"), f)
        for (u in listOf("https://example.org/atlas.js", "https://atlas.invalid.example.org/atlas.js", "file:///C:/atlas.js", "http://atlas.invalid/atlas.js")) assertNull(AtlasFiles.read(u), u)
        assertEquals("text/javascript", AtlasFiles.mime("/rooms/life.js")); assertEquals("application/octet-stream", AtlasFiles.mime("/models/heart.atm"))
    }

    /** Every model that is named is there, every picture too, and the page asks for nothing outside. */
    @Test fun thePageIsWholeAndStaysOffline() {
        val js = AtlasFiles.read("${AtlasFiles.ORIGIN}/atlas.js")!!.decodeToString(); val part = js.substringAfter("const M = {").substringBefore("\n}\n")
        val ids = Regex("(?:^|[ {])([a-z]+): \\[(?:O|'[a-z]+'), '[A-Z0-9]").findAll(part).map { it.groupValues[1] }.toList(); assertTrue(ids.size >= 40, "$ids"); assertEquals(ids.size, ids.toSet().size)
        for (i in ids) assertNotNull(AtlasFiles.read("${AtlasFiles.ORIGIN}/thumbs/$i.webp"), "no picture of $i")
        for (m in Regex("(?:file|load)\\('([a-z]+)'").findAll(js)) assertNotNull(AtlasFiles.read("${AtlasFiles.ORIGIN}/models/${m.groupValues[1]}.atm"), m.value)
        for (f in listOf("atlas.js", "own.js", "store.js", "move.js", "models.js", "scene.js", "geo.js", "kit.js", "info.js", "rooms/life.js", "rooms/science.js", "rooms/chemistry.js", "rooms/physics.js", "rooms/world.js", "rooms/tech.js", "index.html", "atlas.css")) assertFalse(Regex("https?://").containsMatchIn(AtlasFiles.read("${AtlasFiles.ORIGIN}/$f")!!.decodeToString().replace("http://www.w3.org/2000/svg", "")), "$f names an address")
        assertTrue("default-src 'none'" in AtlasFiles.read(AtlasFiles.HOME)!!.decodeToString())
    }

    /** The models that move are listed by their own files: each has a picture, one name of its own, and can be asked for. */
    @Test fun everyMovingModelIsWhole() {
        val js = AtlasFiles.read("${AtlasFiles.ORIGIN}/atlas.js")!!.decodeToString(); val ids = ArrayList<String>()
        for (f in listOf("chemistry", "physics", "world", "tech")) {
            assertTrue("./rooms/$f.js" in js, f); val room = AtlasFiles.read("${AtlasFiles.ORIGIN}/rooms/$f.js")!!.decodeToString().substringAfter("export const SIMS = {")
            val here = Regex("(?m)^  ([a-z]+): \\['[a-z]+', '").findAll(room).map { it.groupValues[1] }.toList(); assertTrue(here.size >= 4, "$f: $here"); ids += here
        }
        assertEquals(21, ids.size, "$ids"); assertEquals(ids.size, ids.toSet().size)
        for (i in ids) assertNotNull(AtlasFiles.read("${AtlasFiles.ORIGIN}/thumbs/$i.webp"), "no picture of $i")
    }

    @Test fun aPictureRemembersItsViewAndOpensItAgain() = runTest {
        val (app, e) = open(); val said = ArrayList<String>(); app.shell.atlasOpen = true; app.atlas.run = { said += it }; app.atlas.hear("""{"t":"ready"}"""); assertTrue(app.atlas.ready); assertTrue("\"can\"" in said.single())
        app.atlas.hear("""{"t":"picture","png":"${picture()}","w":300,"h":200,"view":$view}"""); settle()
        val p = e.pages[0]; val el = e.state.elements(p.id).single(); assertEquals(ElementKind.Image, el.type); assertEquals(1.5f, el.w / el.h, 0.01f); assertTrue(el.x >= 0 && el.y >= 0 && el.x + el.w <= p.width + .1f && el.y + el.h <= p.height + .1f)
        val link = PageLink.decode(el.link); assertTrue(link is PageLink.Model); assertEquals("3D view", e.describeLink(link))
        // Once more from the page: the atlas gets the same view.
        app.atlas.gone(); app.shell.atlasOpen = false; app.follow(link); assertTrue(app.shell.atlasOpen); app.atlas.run = { said += it }; app.atlas.hear("""{"t":"ready"}"""); assertTrue("\"id\":\"heart\"" in said.last() && "\"ap\":0.5" in said.last(), said.last())
        e.undo(); assertTrue(e.state.elements(p.id).isEmpty(), "one step takes it away"); e.redo(); assertEquals(el.link, e.state.elements(p.id).single().link)
        coroutineContext.cancelChildren()
    }

    @Test fun everyPageSizeGetsAPictureThatFits() = runTest {
        for (size in listOf(PageSize.A4, PageSize.Letter, PageSize(842f, 595f), PageSize(200f, 200f), PageSize(2400f, 300f))) for ((w, h) in listOf(2000 to 120, 120 to 2000, 40 to 40)) {
            val app = AppState(JvmStore.open(null) { 1L }, StandardTestDispatcher(testScheduler), this, { 1L }); app.openNotebook(app.onStore { createNotebook("x", template = Template.Blank, pageSize = size) }); settle(); val e = app.editor!!
            app.atlas.hear("""{"t":"picture","png":"${picture(w, h)}","w":$w,"h":$h,"view":null}"""); settle(); val p = e.pages[0]; val el = e.state.elements(p.id).single()
            assertTrue(el.x >= -.1f && el.y >= -.1f && el.x + el.w <= p.width + .1f && el.y + el.h <= p.height + .1f, "$size $w x $h: ${el.bounds}"); assertNull(el.link)
        }
        coroutineContext.cancelChildren()
    }

    @Test fun brokenOrHostileMessagesDoNothing() = runTest {
        val (app, e) = open(); val n = e.pages.size
        for (m in listOf("", "x", "[]", "{}", """{"t":7}""", """{"t":"picture"}""", """{"t":"picture","png":"%%%","w":3,"h":3}""", """{"t":"picture","png":"QUJDREVGR0hJSktM","w":3,"h":3}""", """{"t":"picture","png":"${picture()}","w":-3,"h":3}""", """{"t":"picture","png":"${picture()}","w":99999,"h":3}""", """{"t":"cards","cards":[7,{"front":"a"},{"back":"b"}]}""", """{"t":"cards"}""", """{"t":"state","view":"x"}""", """{"t":"text","text":"  "}""", """{"t":"ask","part":"heart"}""", """{"t":"open","url":"https://example.org"}""")) app.atlas.hear(m)
        settle(); assertEquals(n, e.pages.size); assertTrue(e.state.elements(e.pages[0].id).isEmpty()); assertFalse(app.shell.aiOpen, "without the AI helper nothing opens")
        for (l in listOf("model:", "model:x", "model:{" + "a".repeat(9000))) assertNull(PageLink.decode(l), l.take(20))
        coroutineContext.cancelChildren()
    }

    @Test fun textAndFlashcardsGoIntoTheNotes() = runTest {
        val (app, e) = open(); app.atlas.hear("""{"t":"text","text":"Aorta\nThe largest artery."}"""); settle(); assertTrue(e.state.elements(e.pages[0].id).single().text!!.startsWith("Aorta"))
        val n = e.pages.size; for (i in 1..3) app.atlas.hear("""{"t":"cards","cards":[{"front":"What is this? Part $i","back":"Name $i"}]}"""); settle()
        assertEquals(n + 1, e.pages.size, "cards made one after another share a page"); assertEquals(3, e.state.cards.size); val boxes = e.state.elements(e.pages.first { p -> e.state.elements(p.id).size == 6 }.id)
        for (a in boxes) for (b in boxes) if (a !== b) assertFalse(a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h, "cards overlap")
        for (i in 1..60) app.atlas.hear("""{"t":"cards","cards":[{"front":"${"Long question $i ".repeat(8)}","back":"${"Long answer $i ".repeat(8)}"}]}"""); settle(); assertEquals(63, e.state.cards.size); assertTrue(e.pages.size > n + 2)
        // The page they stood on is gone: a new one is made.
        coroutineContext.cancelChildren()
    }

    @Test fun theLastViewIsKeptForTheNextTime() = runTest {
        val box = Box(); val (app, _) = open(box); app.atlas.hear("""{"t":"state","view":$view}"""); settle()
        val again = AppState(box.store, StandardTestDispatcher(testScheduler), this, { 1_000L }); again.settings.load(); settle(); val said = ArrayList<String>(); again.openNotebook(box.store.createNotebook("b", template = Template.Blank)); settle(); again.atlas.run = { said += it }; again.atlas.look(true); again.atlas.hear("""{"t":"ready"}""")
        assertTrue("heart" in said.last() && "\"light\":true" in said.last(), said.last()); coroutineContext.cancelChildren()
    }

    @Test fun aSelectedWordIsLookedUp() = runTest {
        val (app, e) = open(); val said = ArrayList<String>(); val p = e.pages[0].id
        app.showIn3D(); settle(); assertFalse(app.shell.atlasOpen); assertNotNull(app.message)
        app.atlas.hear("""{"t":"text","text":"left ventricle"}"""); settle(); app.toggleWeb(); app.showIn3D(); settle(); assertTrue(app.shell.atlasOpen); assertFalse(app.shell.webOpen, "one panel at a time")
        app.atlas.run = { said += it }; app.atlas.hear("""{"t":"ready"}"""); assertTrue("\"find\":\"left ventricle\"" in said.last()); assertFalse("\"view\"" in said.last())
        app.toggleAtlas(); assertFalse(app.shell.atlasOpen); assertEquals(1, e.state.elements(p).size); coroutineContext.cancelChildren()
    }

    @Test fun theAiHelperIsAskedAboutThePart() = runTest {
        val asked = ArrayList<String>(); val (app, _) = open()
        app.ai.net = object : app.anotelly.core.storage.LineHttp { override suspend fun lines(url: String, headers: Map<String, String>, body: String?, onLine: (String) -> Unit) { asked += body.orEmpty() } }
        app.ai.box = object : app.anotelly.core.storage.SecretBox { override fun seal(data: ByteArray) = data; override fun open(data: ByteArray) = data }
        app.atlas.hear("""{"t":"ask","part":"Mitral valve","model":"Heart"}"""); settle(); assertTrue(app.shell.aiOpen); assertTrue(asked.isEmpty(), "nothing is sent before it is set up")
        app.ai.updateKey("k"); app.atlas.hear("""{"t":"ask","part":"Mitral valve","model":"Heart"}"""); settle(); assertTrue("Mitral valve" in asked.single()); assertEquals(AiScope.Nothing, app.ai.scope); coroutineContext.cancelChildren()
    }
}
