package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.model.audio.Recording
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Tabs, side by side, the lock, sync, the scanner and the study plan, through the app's own state. */
class BigFeaturesTest {
    private var now = 1_790_000_000_000L
    private suspend fun TestScope.app(): AppState {
        val store = JvmStore.open(null) { now }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { now }, pointerName = "Mouse")
        app.settings.load(); app.vault.engine = JvmVault(store, { File("none-$it") }, rounds = 10); app.vault.load(); app.books.load(); app.study.load()
        return app
    }
    /** Some work runs on real threads: wait for it, but not for ever. */
    private fun TestScope.until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000; while (true) { advanceUntilIdle(); if (done()) return; check(System.nanoTime() < end) { "Waited too long: $what" }; Thread.sleep(3) } }
    private fun TestScope.open(a: AppState, id: String) { a.openNotebook(id); until("open") { a.editor?.notebookId == id && !a.busy } }
    private fun ink(id: String) = Stroke(id, BrushSpec("pen", 0, 1f), StrokePoints.Builder().add(1f, 2f, 1f).add(3f, 4f, 1f).build())

    @Test fun tabsFollowWhatIsOpened() = runTest {
        val a = app(); val ids = listOf("One", "Two", "Three").map { a.store.createNotebook(it) }
        for (id in ids) open(a, id)
        assertEquals(listOf("One", "Two", "Three"), a.books.tabs.map { it.title })
        a.books.step(1); until("step") { a.editor?.notebookId == ids[0] && !a.busy }
        a.books.closeTab(ids[0]); until("close") { a.editor?.notebookId == ids[1] && !a.busy }
        a.books.move(0, 1); assertEquals(listOf(ids[2], ids[1]), a.books.tabs.map { it.id })
        // They are still there after a restart; a deleted notebook's is not.
        a.closeNotebook(); advanceUntilIdle(); a.store.trash(ids[2]); val again = OpenBooks(a); again.load(); assertEquals(listOf(ids[1]), again.tabs.map { it.id })
        coroutineContext.cancelChildren()
    }

    @Test fun aNotebookBesideThePageAndSwapping() = runTest {
        val a = app(); val x = a.store.createNotebook("X", pageCount = 3); val y = a.store.createNotebook("Y", pageCount = 4)
        open(a, x); a.books.openSide(y, 2); until("side") { a.books.side?.notebookId == y }
        assertTrue(a.isHeld(x) && a.isHeld(y))
        a.books.swap(2); until("swap") { a.editor?.notebookId == y && a.books.side?.notebookId == x && !a.busy }
        a.books.openSide(y, 1); assertSame(a.editor, a.books.side, "the same notebook shares its pages")
        a.closeNotebook(); advanceUntilIdle(); assertNull(a.books.side); assertFalse(a.isHeld(x) || a.isHeld(y))
        coroutineContext.cancelChildren()
    }

    @Test fun lockingAsksWaitsAndSeals() = runTest {
        val a = app(); val id = a.store.createNotebook("Diary"); val p = a.store.load(id).state.pages[0].id
        open(a, id); a.editor!!.perform(listOf(Operation.AddStroke(p, ink("secret")))); a.closeNotebook(); advanceUntilIdle()
        a.vault.lock(listOf(id)); advanceUntilIdle(); val ask = assertIs<VaultState.Ask.Create>(a.vault.ask)
        a.vault.create("correct horse"); a.vault.ask = null; ask.then(); advanceUntilIdle()
        assertTrue(a.vault.isLocked(id)); assertTrue(a.books.tabs.none { it.id == id }); assertEquals(0, a.store.summary(id)!!.pageCount)
        // Within the chosen minutes it opens without asking; later it asks.
        open(a, id); assertEquals(listOf("secret"), a.editor!!.state.strokes(p).map { it.id }); assertTrue(a.vault.secret)
        a.closeNotebook(); advanceUntilIdle(); assertTrue(a.vault.isLocked(id)); assertFalse(a.isHeld(id))
        now += 6 * 60_000; a.openNotebook(id); advanceUntilIdle(); val pass = assertIs<VaultState.Ask.Passcode>(a.vault.ask); assertNull(a.editor)
        repeat(5) { assertNull(a.vault.tryPasscode(id, "wrong")) }; assertTrue(a.vault.waiting() in 25..30)
        assertNull(a.vault.tryPasscode(id, "correct horse"), "not even the right one during the wait")
        // Starting the app again does not shorten the wait.
        advanceUntilIdle(); val fresh = VaultState(a).also { it.engine = a.vault.engine; it.load() }; assertTrue(fresh.waiting() in 25..30)
        now += 31_000; val key = assertNotNull(a.vault.tryPasscode(id, "correct horse")); a.vault.ask = null; pass.then(key); until("unlock") { a.editor?.notebookId == id && !a.busy }
        // Coming back after a long time away closes it.
        a.vault.wentAway(); now += 6 * 60_000; a.vault.cameBack(); advanceUntilIdle(); assertNull(a.editor); assertEquals(0, a.store.summary(id)!!.pageCount)
        a.vault.unlock(id, "Diary"); advanceUntilIdle(); assertIs<VaultState.Ask.Passcode>(a.vault.ask).then(key); advanceUntilIdle()
        assertFalse(a.vault.isLocked(id)); assertEquals(1, a.store.summary(id)!!.pageCount)
        coroutineContext.cancelChildren()
    }

    @Test fun whatACrashLeftOpenIsSealedAtTheStart() = runTest {
        val a = app(); val id = a.store.createNotebook("Diary"); a.vault.create("1234"); a.vault.lock(listOf(id)); advanceUntilIdle()
        val key = a.vault.engine!!.unlock("1234")!!; a.vault.engine!!.open(id, key); assertEquals(1, a.store.summary(id)!!.pageCount)
        val fresh = VaultState(a).also { it.engine = a.vault.engine; it.load() }
        assertTrue(fresh.isLocked(id)); assertEquals(0, a.store.summary(id)!!.pageCount)
        coroutineContext.cancelChildren()
    }

    private class FakeSync(val dir: File, override val deviceName: String) : SyncPlatform {
        override val folderHint = ""
        override fun folder(where: String) = FolderPlace(dir); override fun chooseFolder(done: (String) -> Unit) = done("x")
        override fun connect(address: String, code: String): SyncPlace = throw SyncException("no"); override fun newCode() = newPairingCode()
        override fun readPdf(id: String): ByteArray? = null; override fun writePdf(id: String, data: ByteArray) {}; override fun hasPdf(id: String) = false
    }
    @Test fun twoAppsMeetInAFolder() = runTest {
        val dir = File.createTempFile("meet", "").also { it.delete() }
        try {
            val pc = app(); val tab = app(); pc.sync.platform = FakeSync(dir, "PC"); tab.sync.platform = FakeSync(dir, "Tablet")
            val id = pc.store.createNotebook("Shared"); val p = pc.store.load(id).state.pages[0].id; val own = pc.store.createNotebook("Diary"); pc.vault.create("1234"); pc.vault.lock(listOf(own)); advanceUntilIdle()
            fun sync(a: AppState) { a.sync.now(); until("sync") { !a.sync.running }; assertFalse(a.sync.problem, a.sync.status) }
            pc.sync.choose(SyncWay.Folder); until("first") { !pc.sync.running && pc.sync.lastAt > 0 }; tab.sync.choose(SyncWay.Folder); until("second") { !tab.sync.running && tab.sync.lastAt > 0 }
            assertEquals("Shared", tab.store.summary(id)?.title); assertNull(tab.store.summary(own), "a locked notebook never leaves")
            assertTrue(dir.walk().none { it.name == own }); assertEquals(setOf("PC", "Tablet"), tab.sync.devices.map { it.first }.toSet())
            // The tablet writes while the notebook is open on the PC: it waits there, and comes in on closing.
            open(pc, id); now += 1000; open(tab, id); tab.editor!!.perform(listOf(Operation.AddStroke(p, ink("t")))); tab.closeNotebook(); until("sent") { !tab.sync.running && tab.editor == null }; sync(tab)
            pc.sync.now(); until("wait") { !pc.sync.running }; assertTrue("Shared" in pc.sync.status); assertTrue(pc.editor!!.state.strokes(p).isEmpty())
            pc.closeNotebook(); until("merge") { !pc.sync.running && pc.store.load(id).state.strokes(p).isNotEmpty() }
            open(pc, id); assertEquals(listOf("t"), pc.editor!!.state.strokes(p).map { it.id })
        } finally { dir.deleteRecursively(); coroutineContext.cancelChildren() }
    }

    @Test fun scannedSheetsBecomePages() = runTest {
        val a = app(); val id = a.store.createNotebook("Notes"); open(a, id)
        fun png(p: Pixels): PickedImage { val b = BufferedImage(p.width, p.height, BufferedImage.TYPE_INT_ARGB); b.setRGB(0, 0, p.width, p.height, p.data, 0, p.width); return PickedImage(ByteArrayOutputStream().also { ImageIO.write(b, "png", it) }.toByteArray(), "image/png", p.width, p.height) }
        a.capture.encode = { p, _, _ -> png(p) }
        val photo = png(Pixels(400, 500, IntArray(200_000) { i -> if (i % 400 in 60..339 && i / 400 in 50..449) -0x141414 else -0xcfd3d8 }))
        val job = app.anotelly.core.ui.shell.ScanJob(a.capture); a.shell.bench = app.anotelly.core.ui.shell.Bench.Scan(job)
        // Photos that arrive while the scanner is open go into it.
        a.capture.place(emptyList(), listOf(photo, photo), null, false); until("paper") { job.sheets.size == 2 && job.sheets.all { it.found == true } }
        assertEquals(.15f, job.sheets[0].edit.corners[0], .02f)
        val before = a.editor!!.pages.size; job.finish("Scan") { a.shell.bench = null }; until("pages") { a.editor!!.pages.size == before + 2 }
        val added = a.editor!!.pages[1]; assertEquals(400f / 280f, added.height / added.width, .03f); assertNotNull(added.background)
        a.editor!!.undo(); assertEquals(before, a.editor!!.pages.size, "one undo takes the scan away")
        job.newBook = true; job.finish("Scan of today") {}; until("book") { a.editor?.title == "Scan of today" && a.editor!!.pages.size == 2 && !a.busy }
        coroutineContext.cancelChildren()
    }

    @Test fun thePlanTicksOffAndOpensTheRightPage() = runTest {
        val a = app(); val id = a.store.createNotebook("Biology", pageCount = 12); val today = a.activity.today
        var told: Map<Long, String> = emptyMap(); a.study.reminders = object : Reminders { override suspend fun allow() = true; override fun set(minute: Int?, words: Map<Long, String>) { told = words } }
        a.study.change(StudyPlan(listOf(Exam("e", "Biology exam", today + 4, listOf(ExamBook(id))))).copy(remindAt = 1080)); advanceUntilIdle()
        val tasks = a.study.schedule.on(today); assertTrue(tasks.isNotEmpty()); assertTrue(told.getValue(today).endsWith("Biology exam"))
        tasks.forEach(a.study::tick); assertTrue(a.study.schedule.on(today).all { it.done }); assertTrue(a.study.progress(a.study.plan.exams[0]) > 0f); assertEquals(tasks.sumOf { it.pages.size }, a.activity.log.on(today).reviews)
        a.study.tick(a.study.schedule.on(today).first()); assertFalse(a.study.schedule.on(today).first().done)
        now += 86_400_000; val s = StudyState(a); advanceUntilIdle(); s.load(); val t = s.schedule.on(today + 1).first(); assertTrue(t.pages.isNotEmpty())
        s.go(t); until("page") { a.editor?.notebookId == id && !a.busy }
        coroutineContext.cancelChildren()
    }

    /** A microphone that hears a tone for [seconds], then nothing more; a loudspeaker that counts. */
    private inner class FakeSound(var seconds: Int, val allow: Boolean = true) : SoundDevices {
        @Volatile var heard = 0L; @Volatile var played = 0L; @Volatile var stopAt = Long.MAX_VALUE; val sound = ArrayList<Short>(); var micClosed = 0; var ended = 0
        override suspend fun allowed() = allow
        override fun microphone() = object : SoundIn {
            override fun read(into: ShortArray): Int { if (heard >= seconds * 16_000L) return 0; for (i in into.indices) into[i] = (9000 * kotlin.math.sin((heard + i) * .2)).toInt().toShort(); heard += into.size; now += into.size / 16; return into.size }
            override fun close() { micClosed++ }
        }
        override fun speaker() = object : SoundOut {
            override fun write(pcm: ShortArray, n: Int) { while (played >= stopAt) Thread.sleep(2); played += n; for (i in 0 until n) sound += pcm[i] }
            override fun close(drain: Boolean) { ended++ }
        }
    }

    @Test fun recordingIsKeptPieceByPieceLinkedToInkAndPlayedBack() = runTest {
        val a = app(); val id = a.store.createNotebook("Lecture"); val p = a.store.load(id).state.pages[0].id; open(a, id)
        val dev = FakeSound(70); a.sound.devices = dev; val e = a.editor!!; val began = now
        a.sound.record(); until("two pieces") { (a.sound.current?.pieces?.size ?: 0) >= 2 }
        // What is safe does not need the end of the recording.
        assertEquals(2, Recording.decode(a.store.load(id).state.meta.audio.values.single())!!.pieces.size)
        e.perform(listOf(Operation.AddStroke(p, ink("w").copy(startMs = began + 45_000)))); a.sound.play("x"); assertEquals("Stop recording first.", a.message)
        until("all heard") { dev.heard >= 70 * 16_000L && a.sound.positionMs >= 70_000 }; a.sound.mark("Important"); a.sound.stop(); until("stopped") { a.sound.mode == SoundState.Mode.Off }
        val r = a.sound.recordings(e).single(); assertEquals(70_000, r.lengthMs); assertEquals(listOf("Important"), r.marks.map { it.label }); assertEquals(1, dev.micClosed)
        assertEquals(45_000.0, a.sound.heardAt(e, began + 45_000)!!.second.toDouble(), 60.0)
        // Undo takes back the writing, never the recording.
        repeat(5) { e.undo() }; assertEquals(3, a.sound.recordings(e).single().pieces.size)
        a.sound.play(r.id, 60_000); until("played") { a.sound.mode == SoundState.Mode.Paused }
        assertEquals(10 * 16_000L, dev.played); assertTrue(dev.sound.maxOf { it } in 8000..10000, "it sounds as loud as it was"); assertEquals(1, dev.ended)
        // Twice as fast takes half as long.
        dev.played = 0; a.sound.changeSpeed(2f); a.sound.seek(50_000); a.sound.resume(); until("fast") { a.sound.mode == SoundState.Mode.Paused && dev.ended == 2 }; assertEquals(10 * 16_000.0, dev.played.toDouble(), 2500.0)
        var bytes = 0L; a.sound.export(e, r) { bytes += it.size }; assertEquals(44 + 70 * 16_000 * 2L, bytes)
        a.closeNotebook(); advanceUntilIdle(); open(a, id); assertEquals(70_000, a.sound.recordings(a.editor!!).single().lengthMs)
        coroutineContext.cancelChildren()
    }

    @Test fun aTakenOrUnpluggedMicrophoneDoesNotEndTheRecording() = runTest {
        val a = app(); val id = a.store.createNotebook("Lecture"); open(a, id)
        val dev = object : SoundDevices {
            @Volatile var taken = false; @Volatile var there = true; @Volatile var heard = 0L; @Volatile var limit = 5 * 16_000L; @Volatile var opened = 0; @Volatile var closed = 0
            override var interrupted: (() -> Unit)? = null
            override fun microphone(): SoundIn { if (!there) throw SoundException("none"); opened++; return object : SoundIn {
                override val silenced get() = taken
                override fun read(into: ShortArray): Int { if (!there) return -1; if (taken) { Thread.sleep(2); into.fill(0); now += into.size / 16; return into.size }; if (heard >= limit) return 0; into.fill(5000); heard += into.size; now += into.size / 16; return into.size }
                override fun close() { closed++ }
            } }
            override fun speaker() = object : SoundOut { override fun write(pcm: ShortArray, n: Int) { Thread.sleep(1) }; override fun close(drain: Boolean) {} }
        }
        val s = a.sound; s.devices = dev; s.record(); until("five seconds") { s.positionMs >= 5000 }
        // A call takes the microphone: what was heard is safe at once, the silence is left out, and it goes on afterwards.
        dev.taken = true; until("call") { s.waiting && s.current!!.pieces.isNotEmpty() }; assertTrue(s.recording); assertEquals(5000, s.current!!.lengthMs)
        dev.limit += 4 * 16_000L; dev.taken = false; until("after the call") { !s.waiting && s.positionMs >= 9000 }
        // Unplugged, then plugged in again: a new microphone is opened and the old one closed.
        dev.there = false; until("unplugged") { s.waiting && s.current!!.pieces.size == 2 }; assertTrue(s.recording)
        dev.limit += 3 * 16_000L; dev.there = true; until("plugged in") { !s.waiting && s.positionMs >= 12_000 }; assertEquals(2, dev.opened)
        // Stop works while there is no microphone, too.
        dev.there = false; until("gone again") { s.waiting }; s.stop(); until("stopped") { s.mode == SoundState.Mode.Off }
        // One buffer (50 ms) can be read just as the call begins or ends.
        val r = s.recordings(a.editor!!).single(); assertTrue(r.lengthMs in 12_000L..12_100L, "${r.lengthMs}"); assertEquals(3, r.pieces.size); assertEquals(dev.opened, dev.closed); assertFalse(s.waiting)
        // A call while listening pauses, and Play goes on.
        s.play(r.id); until("playing") { s.positionMs > 0 }; dev.interrupted!!(); until("paused") { s.mode == SoundState.Mode.Paused }; s.resume(); assertEquals(SoundState.Mode.Playing, s.mode); s.stop()
        coroutineContext.cancelChildren()
    }

    @Test fun closingWhileRecordingKeepsTheLastSecondsAndAskingComesFirst() = runTest {
        val a = app(); val id = a.store.createNotebook("Lecture"); open(a, id)
        a.sound.devices = FakeSound(5, allow = false); a.sound.record(); until("refused") { a.sound.mode == SoundState.Mode.Off }; assertTrue("microphone" in a.message.orEmpty()); assertTrue(a.sound.recordings(a.editor!!).isEmpty())
        val dev = FakeSound(5); a.sound.devices = dev; a.sound.record(); until("heard") { a.sound.positionMs >= 5000 }
        a.closeNotebook(); until("closed") { !a.isHeld(id) }
        assertEquals(5000, Recording.decode(a.store.load(id).state.meta.audio.values.single())!!.lengthMs); assertEquals(1, dev.micClosed)
        // Paused time is not in the recording.
        val two = FakeSound(3); a.sound.devices = two; open(a, id); a.sound.record(); until("first") { a.sound.positionMs >= 3000 }; a.sound.pauseRecording(); two.seconds = 6; until("silent") { two.heard >= 6 * 16_000L }; a.sound.resumeRecording(); two.seconds = 8; until("again") { a.sound.positionMs >= 5000 }
        a.sound.stop(); until("off") { a.sound.mode == SoundState.Mode.Off }; val r = a.sound.recordings(a.editor!!).last(); assertEquals(5000, r.lengthMs); assertEquals(2, r.pieces.size)
        // Deleting one that is still running: it is gone, and undo brings back all of it.
        val three = FakeSound(4); a.sound.devices = three; a.sound.record(); until("third") { a.sound.positionMs >= 4000 }; val before = a.sound.recordings(a.editor!!).size
        a.sound.delete(a.editor!!, a.sound.current!!); until("deleted") { a.sound.mode == SoundState.Mode.Off && a.sound.recordings(a.editor!!).size == before }
        a.editor!!.undo(); assertEquals(4000, a.sound.recordings(a.editor!!).maxBy { it.startedAt }.lengthMs)
        coroutineContext.cancelChildren()
    }
}
