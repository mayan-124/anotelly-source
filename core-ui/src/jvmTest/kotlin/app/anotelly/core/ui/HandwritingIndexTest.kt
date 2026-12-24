package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.FileSearchCache
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.SearchCache
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class HandwritingIndexTest {
    @Test fun phraseRankAndHiddenDuplicates() {
        fun hit(text: String, options: List<String> = emptyList()) = rankedMatches(listOf(
            SearchWord(text, options, Rect(10f, 1f, 18f, 6f)),
            SearchWord("study", emptyList(), Rect(1f, 2f, 8f, 7f))
        ), text, "study notes", false, false).single()
        val pages = listOf(hit("nates"), hit("memos", listOf("notes")), hit("notes"))
        assertEquals(listOf("notes","memos","nates"), pages.sortedBy { it.matchRank }.map { it.pageId })
        assertEquals(2, pages.first().rects.size)
        val typed = SearchWord("study notes", emptyList(), Rect(1f, 2f, 8f, 7f))
        assertEquals(1, rankedMatches(listOf(typed, typed), "p", "study notes", false, true).size)
    }

    private class Fake : HandwritingRecognizer {
        var calls = 0
        override val downloadable = false
        override val languages = listOf(RecognitionLanguage("en", "English"))
        override suspend fun modelState(tag: String) = ModelState.Ready
        override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
            calls++
            return listOf("sample", "simple")
        }
    }
    private fun page(n: Int, revision: Int = 0): SearchPage {
        val ink = (0..9).map { i ->
            val points = StrokePoints.Builder()
            points.add(5f, i * 45f, 0.5f, timeMs = 0)
            points.add(12f, i * 45f + 12f, 0.5f, timeMs = 30)
            Stroke("s$n-$i-$revision", BrushSpec("pen", -1, 2f), points.build(), 1000L)
        }
        return SearchPage("p$n", ink, emptyList())
    }

    @Test fun rebuildAndWarmLookup() = runBlocking {
        val engine = Fake()
        val index = HandwritingIndex(engine)
        val pages = (1..50).map { page(it) }
        val options = ReadingOptions("en")
        suspend fun measure(q: String): Double {
            val start = System.nanoTime()
            for (p in pages) assertEquals(10, index.find("book", p, options, q).first.size)
            return (System.nanoTime() - start) / 1e6
        }
        val cold = List(20) { index.reset(); measure("sample") }.sorted()
        val calls = engine.calls
        val warm = List(20) { measure(if (it % 2 == 0) "simple" else "samplx") }.sorted()
        assertEquals(calls, engine.calls)
        val start = System.nanoTime()
        index.find("book", page(1, 1), options, "sample")
        val update = (System.nanoTime() - start) / 1e6
        assertTrue(engine.calls > calls)
        println("50 pages x 10 fake words. Payload ${index.payloadBytes()} bytes. Cold p50/p95 ${cold[9]}/${cold[18]} ms, warm ${warm[9]}/${warm[18]} ms. Page update $update ms")
        index.retain("book", emptySet())
        assertEquals(0, index.payloadBytes())
    }

    @Test fun liveWarmSearchReusesHashButRechecksEditsAndVisibility() = runBlocking {
        val root = Files.createTempDirectory("ink-live-scope").toFile()
        try {
            val original = page(1)
            val info = PageInfo(original.id, Template.Blank, 600f, 800f)
            val state = NotebookState(NotebookMeta("book", "Dummy", 1L, 1L))
            state.restorePage(info, original.ink)
            val live = SearchPage.LiveScope(state)
            val stored = FileSearchCache(root, "fake")
            var hashes = 0
            val disk = object : SearchCache by stored {
                override fun revision(strokes: List<Stroke>, options: List<String>): String {
                    hashes++
                    return stored.revision(strokes, options)
                }
            }
            val engine = Fake()
            val index = HandwritingIndex(engine, disk)
            val options = ReadingOptions("en")
            fun List<PdfHit>.values() = map { Triple(it.matchRank, it.rects, it.snippet) }
            suspend fun find(snapshot: SearchPage = live.snapshot(info), query: String = "sample"): List<PdfHit> {
                val (hits, skipped) = index.find("book", snapshot, options, query)
                assertFalse(skipped)
                return hits
            }

            val before = find()
            assertEquals(10, before.size)
            assertEquals(1, hashes)
            val calls = engine.calls
            assertEquals(before.values(), find().values())
            assertEquals(10, find(query = "simple").size)
            assertEquals(before.values(), find().values())
            assertEquals(1, hashes)
            assertEquals(calls, engine.calls)

            val ink = original.ink.first()
            assertTrue(state.apply(Operation.EraseStroke(info.id, ink.id)))
            assertTrue(state.apply(Operation.AddStroke(info.id, ink.copy(points = ink.points.translated(25f, 0f)), 0)))
            assertEquals(original.ink.map { it.id }, live.snapshot(info).ink.map { it.id })
            val moved = find()
            assertEquals(2, hashes)
            assertEquals(before.map { it.matchRank }, moved.map { it.matchRank })
            assertNotEquals(before.map { it.rects }, moved.map { it.rects })

            val strokeRevision = state.strokeRevision(info.id)
            val cover = PageElement("cover", "inktext", 1f, 2f, 30f, 20f, text = "reviewed",
                strokeIds = listOf(ink.id), outlineAsset = "outline")
            assertTrue(state.apply(Operation.PutAsset(Asset("outline", "application/octet-stream", byteArrayOf(1)))))
            assertTrue(state.apply(Operation.PutElement(info.id, cover)))
            assertEquals(strokeRevision, state.strokeRevision(info.id))
            assertEquals(9, find().size)
            assertEquals(3, hashes)
            assertTrue(state.apply(Operation.RemoveElement(info.id, cover.id)))
            assertEquals(moved.values(), find().values())
            assertEquals(4, hashes)

            val reopened = SearchPage.LiveScope(state).snapshot(info)
            assertNull(reopened.copy().liveRevision)
            assertEquals(moved.values(), find(reopened).values())
            assertEquals(5, hashes)
            val textOnly = SearchPage("plain", emptyList(), listOf(SearchWord("typed sample", emptyList(), Rect(1f, 1f, 4f, 6f))))
            assertEquals(1, find(textOnly).size)
            assertEquals(5, hashes)
        } finally { root.deleteRecursively() }
    }

    @Test fun libraryProjectionMatchesRankAndCoveredInkAndFallsBackForLoggedEdits() = runBlocking {
        val fixture = page(1)
        val first = PageInfo(fixture.id, Template.Blank, 600f, 800f)
        val second = first.copy(id = "second")
        val store = JvmStore.open(null) { 1L }
        val source = NotebookState(NotebookMeta("book", "Dummy", 1L, 1L))
        val covered = fixture.ink.first().id
        val elements = listOf(
            PageElement("word", "inktext", 1f, 2f, 30f, 20f, text = "reviewed",
                strokeIds = listOf(covered), outlineAsset = "outline"),
            PageElement("photo", "image", 10f, 100f, 100f, 100f, assetId = "photo"),
        )
        source.restorePage(first, fixture.ink, elements)
        source.restorePage(second, emptyList(), listOf(PageElement("typed", "text", 1f, 2f, 30f, 20f, text = "ledger")))
        source.restoreAsset(Asset("outline", "application/octet-stream", byteArrayOf(1)))
        source.restoreAsset(Asset("photo", "image/png", ByteArray(512 * 1024 + 17) { it.toByte() }))
        store.importNotebook(source, emptyList())

        suspend fun hits(snapshot: SearchPage, query: String): List<Triple<Int, List<Rect>, String>> {
            val (result, skipped) = HandwritingIndex(Fake()).find("book", snapshot, ReadingOptions("en"), query)
            assertFalse(skipped)
            return result.map { Triple(it.matchRank, it.rects, it.snippet) }
        }
        val legacy = store.load("book", lazy = true).state
        val reader = store.openLibraryFind("book")
        assertEquals(listOf(first.id, second.id), reader.pageIds)
        val actual = assertNotNull(reader.page(first.id)).toSearchPage()
        val expected = legacy.searchPage(first)
        assertEquals(expected, actual)
        assertFalse(actual.ink.any { it.id == covered })
        assertEquals(9, hits(actual, "sample").size)
        assertEquals(1, hits(actual, "reviewed").size)
        for (query in listOf("sample", "simple", "reviewed")) assertEquals(hits(expected, query), hits(actual, query))
        assertEquals(1, hits(assertNotNull(reader.page(second.id)).toSearchPage(), "ledger").size)

        val edit = PageElement("pending", "text", 1f, 30f, 30f, 20f, text = "uncommitted snapshot text")
        store.append("book", listOf(Operation.PutElement(first.id, edit)))
        assertNull(reader.page(first.id)) // no mixed-revision page from an earlier projected view
        val fallback = assertNotNull(store.openLibraryFind("book").page(first.id)).toSearchPage()
        assertEquals(store.load("book", lazy = true).state.searchPage(first), fallback)
        assertEquals(1, hits(fallback, "snapshot text").size)
    }

    @Test fun libraryReadersDoNotReturnTextAfterTrashOrDelete() {
        val store = JvmStore.open(null) { 1L }
        fun book(id: String, text: String, pending: Boolean): Pair<String, app.anotelly.core.storage.LibraryFindBook> {
            val page = PageInfo("page-$id", Template.Blank, 600f, 800f)
            val element = PageElement("typed", "text", 1f, 2f, 30f, 20f, text = text)
            val source = NotebookState(NotebookMeta(id, "Dummy", 1L, 1L))
            source.restorePage(page, emptyList(), if (pending) emptyList() else listOf(element))
            store.importNotebook(source, emptyList())
            if (pending) store.append(id, listOf(Operation.PutElement(page.id, element)))
            return page.id to store.openLibraryFind(id)
        }
        val (cleanPage, projected) = book("clean", "projected text", pending = false)
        val (dirtyPage, fallback) = book("dirty", "pending text", pending = true)
        val (otherPage, other) = book("other", "still active", pending = true)
        assertEquals("projected text", projected.page(cleanPage)?.drawnElements?.single()?.text)
        assertEquals("pending text", fallback.page(dirtyPage)?.drawnElements?.single()?.text)
        assertTrue(projected.isCurrent() && fallback.isCurrent()) // results read before recognition would be publishable

        store.trash("clean")
        store.deleteNotebook("dirty")
        assertEquals(listOf(null, null), listOf(
            projected.page(cleanPage)?.drawnElements?.single()?.text,
            fallback.page(dirtyPage)?.drawnElements?.single()?.text,
        ))
        assertFalse(projected.isCurrent())
        assertFalse(fallback.isCurrent())
        assertTrue(store.openLibraryFind("clean").pageIds.isEmpty())
        assertTrue(store.openLibraryFind("dirty").pageIds.isEmpty())
        assertTrue(other.isCurrent()) // do not invalidate unrelated notebooks
        val updated = PageElement("typed", "text", 1f, 2f, 30f, 20f, text = "edited at the same time")
        store.append("other", listOf(Operation.PutElement(otherPage, updated)))
        assertFalse(other.isCurrent())
        assertNull(other.page(otherPage))
        assertEquals(updated.text, store.openLibraryFind("other").page(otherPage)?.drawnElements?.single()?.text)
    }

    @Test fun restartCorruptionAndRevisionIsolation() = runBlocking {
        val root = Files.createTempDirectory("ink-index").toFile()
        try {
            val engine = Fake()
            fun reopen(reader: String = "fake", saving: Boolean = false) =
                HandwritingIndex(engine, FileSearchCache(root, reader)) { saving }
            val p = page(1)
            val options = ReadingOptions("en")
            val expected = reopen().find("book", p, options, "simple")
            assertEquals(10, expected.first.size)
            fun checkHits(actual: Pair<List<PdfHit>, Boolean>) {
                fun fields(hit: PdfHit) = listOf(hit.pdfPage, hit.start, hit.end, hit.rects, hit.snippet, hit.pageId)
                assertFalse(actual.second)
                assertEquals(expected.first.map(::fields), actual.first.map(::fields))
            }
            val calls = engine.calls
            val offline = reopen(saving = true)
            checkHits(offline.find("book", p, options, "simple"))
            assertTrue(offline.find("other", p, options, "simple").second)
            assertTrue(offline.find("book", p.copy(id = "other"), options, "simple").second)
            val moved = p.copy(ink = p.ink.map { it.copy(points = p.ink.last().points) })
            for (changed in listOf(moved, page(1, 1), p.copy(ink = p.ink.reversed()))) {
                val result = offline.find("book", changed, options, "simple")
                assertTrue(result.second && result.first.isEmpty())
            }
            for (changed in listOf(options.copy(language = "fr"), options.copy(dictionary = listOf("term")),
                options.copy(pauseMs = 300), options.copy(gapShare = 1f), options.copy(keepNumbers = false)))
                assertTrue(offline.find("book", p, changed, "simple").second)
            assertTrue(reopen("other", true).find("book", p, options, "simple").second)
            assertEquals(calls, engine.calls)
            val file = root.listFiles()!!.single()
            val bytes = file.readBytes()
            for (damage in listOf(bytes.copyOf(7), bytes.copyOf().apply { this[lastIndex] = (last() + 1).toByte() })) {
                file.writeBytes(damage)
                assertTrue(reopen(saving = true).find("book", p, options, "simple").second)
                val before = engine.calls
                checkHits(reopen().find("book", p, options, "simple"))
                assertTrue(engine.calls > before)
                checkHits(reopen(saving = true).find("book", p, options, "simple"))
            }
            offline.reset()
            assertTrue(offline.find("book", p, options, "simple").second)
            assertTrue(root.listFiles()!!.isEmpty())
            val blocked = root.resolve("file").apply { writeText("unrelated") }
            val unavailable = HandwritingIndex(engine, FileSearchCache(blocked, "fake"))
            checkHits(unavailable.find("book", p, options, "simple"))
            assertEquals("unrelated", blocked.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun diskLookupTiming() = runBlocking {
        val root = Files.createTempDirectory("ink-timing").toFile()
        try {
            val engine = Fake()
            val pages = (1..50).map { page(it) }
            val disk = FileSearchCache(root, "fake")
            suspend fun timed(index: HandwritingIndex): Double {
                val start = System.nanoTime()
                pages.forEach { assertEquals(10, index.find("book", it, ReadingOptions("en"), "sample").first.size) }
                return (System.nanoTime() - start) / 1e6
            }
            val index = HandwritingIndex(engine, disk)
            val build = timed(index)
            val calls = engine.calls
            val restart = List(20) { timed(HandwritingIndex(engine, disk)) }.sorted()
            val warm = List(20) { timed(index) }.sorted()
            assertEquals(calls, engine.calls)
            println("Disk bytes ${root.listFiles()!!.sumOf { it.length() }} build $build restart ${restart[9]}/${restart[18]} warm ${warm[9]}/${warm[18]} ms")
        } finally { root.deleteRecursively() }
    }

    @Test fun skipUnavailableInkButRetainText() = runBlocking {
        val engine = Fake()
        val index = HandwritingIndex(engine) { true }
        val page = page(1).copy(text = listOf(SearchWord("Typed note", emptyList(), Rect(1f,1f,4f,6f))))
        val (hits, skipped) = index.find("book", page, ReadingOptions("en"), "typed")
        assertTrue(skipped)
        assertEquals(0, engine.calls)
        assertEquals(page.id, hits.single().pageId)
    }
}
