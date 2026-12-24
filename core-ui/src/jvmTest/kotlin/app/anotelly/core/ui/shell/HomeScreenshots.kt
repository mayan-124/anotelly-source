package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.JvmVault
import app.anotelly.core.storage.SyncException
import app.anotelly.core.storage.SyncPlace
import app.anotelly.core.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the library with made-up notebooks. With ANOTELLY_SHOTS set (a folder) the pictures are written there, to look
 * at; without it one render checks that the screen draws, so the normal run stays fast.
 */
class HomeScreenshots {
    private val day = 86_400_000L
    private var now = 1_790_000_000_000L

    /** Lines and a scribble instead of a real first page. */
    private val fakePage: @Composable (String, Long, Modifier) -> Unit = { id, _, m ->
        Canvas(m) {
            val n = id.hashCode().mod(5) + 4
            for (i in 1..n) drawLine(Color(0xFF2B3A67), Offset(size.width * .12f, size.height * i / 12f), Offset(size.width * (.45f + (i * 37 % 40) / 100f), size.height * i / 12f), size.width / 70f)
        }
    }

    private suspend fun TestScope.library(books: Boolean): AppState {
        val store = JvmStore.open(null) { now }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { now }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        if (books) {
            val school = store.createFolder("School")
            store.createFolder("Work")
            val titles = listOf("Organic chemistry", "Linear algebra", "Reading journal", "Lab book", "Trip planning", "Sketches", "French vocabulary", "Meeting notes")
            titles.forEachIndexed { i, t ->
                now += day / 3
                val id = store.createNotebook(t, folderId = school.id.takeIf { i % 3 == 0 }, pageCount = 1 + i * 5)
                if (i % 2 == 1) store.setTags(id, listOf("exam"))
                if (i == 1) store.setFavorite(id, true)
                if (i < 7) store.setCoverLook(id, CoverLook(CoverStyle.entries[listOf(0, 1, 2, 3, 6, 4, 9)[i]], COVER_COLOURS[(i * 5 + 1) % 12].second))
                if (i in 0..1) {
                    val p = store.load(id).state.pages[0].id
                    store.append(id, (0..i * 3).map { Operation.PutCard(Flashcard("c$i$it", CardSide(p, 0f, 0f, 9f, 9f), CardSide(p, 0f, 9f, 9f, 9f), createdAt = 1)) })
                }
                store.markOpened(id)
            }
            for (d in listOf(9L, 8L, 7L, 4L, 3L, 2L, 1L)) { now -= d * day; app.activity.edited(12 * d.toInt()); app.activity.reviewed(d.toInt()); now += d * day }
        }
        app.library.refresh()
        advanceUntilIdle()
        return app
    }

    private fun TestScope.shot(app: AppState, name: String, w: Int, h: Int, dark: Boolean = false, scale: Float = 1f, content: @Composable () -> Unit = { LibraryScreen(app, PlatformActions(importPdf = {})) }) {
        val scene = ImageComposeScene((w * scale).toInt(), (h * scale).toInt(), Density(scale), Dispatchers.Unconfined) {
            AnotellyTheme(dark = dark, textScale = app.settings.textSize, strong = app.settings.strongContrast) { CompositionLocalProvider(LocalCoverLoader provides fakePage) { content() } }
        }
        try {
            var t = 0L
            repeat(3) { repeat(6) { t += 16_000_000L; scene.render(t) }; advanceUntilIdle() }
            val img = scene.render(t + 200_000_000L)
            val out = System.getenv("ANOTELLY_SHOTS")
            if (out.isNullOrBlank()) assertTrue(img.width == (w * scale).toInt())
            else File(out).apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }

    @Test
    fun theLibraryDraws() = runTest {
        val app = library(books = true)
        shot(app, "home-wide", 1360, 860)
        if (System.getenv("ANOTELLY_SHOTS").isNullOrBlank()) { coroutineContext.cancelChildren(); return@runTest }
        shot(app, "home-dark", 1360, 860, dark = true)
        shot(app, "home-phone", 400, 860)
        shot(app, "home-tablet", 820, 700, scale = 1.6f)
        app.openSafety(); shot(app, "settings-safe", 1200, 900) { SettingsScreen(app, PlatformActions(backupAll = {}, chooseBackupFolder = {}, testBackup = { _, _ -> null }), "1.0", onPenTest = null) }
        shot(app, "settings-wide", 1200, 800) { SettingsScreen(app, PlatformActions(), "1.0", onPenTest = null) }
        shot(app, "settings-phone", 400, 860, dark = true) { SettingsScreen(app, PlatformActions(), "1.0", onPenTest = null) }
        app.shelf.updateView(ShelfView.List); advanceUntilIdle()
        shot(app, "home-list", 1000, 700)
        app.shelf.updateView(ShelfView.Grid); advanceUntilIdle()
        shot(app, "home-cover", 700, 700) {
            LibraryScreen(app, PlatformActions())
            CoverDialog(app.library.notebooks[1], {}, {})
        }
        shot(app, "home-week", 700, 760) { LibraryScreen(app, PlatformActions()); ActivityDialog(app) {} }
        app.library.setFolderColour(app.library.folders[0].id, 0xB4532F); advanceUntilIdle()
        shot(app, "home-new", 760, 860) { DeskSkin(app) { NewNotebookDialog({}, { _, _, _, _, _ -> }) } }
        val empty = library(books = false)
        shot(empty, "home-empty", 400, 760)
        coroutineContext.cancelChildren()
    }

    /** The study plan, the lock, sync, and the library in other languages. */
    @Test
    fun theLargestWordsDraw() = runTest {
        val app = library(books = true); app.settings.updateTextSize(1.5f); app.settings.updateContrast(true)
        shot(app, "large-home", 1200, 860); shot(app, "large-home-phone", 400, 860); shot(app, "large-settings", 1200, 860) { SettingsScreen(app, PlatformActions(), "1.0", null) }
        DeskTheme.strong = false; coroutineContext.cancelChildren()
    }

    @Test
    fun theStudyPlanAndTheLanguagesDraw() = runTest {
        val app = library(books = true); val today = app.activity.today
        val ids = app.library.notebooks.sortedBy { it.title }.map { it.id }
        app.study.change(StudyPlan(listOf(Exam("a", "Biology", today + 12, ids.take(3).map { ExamBook(it) }), Exam("b", "Chemistry", today + 3, ids.drop(3).map { ExamBook(it) }, perPage = 6f)))); advanceUntilIdle()
        app.study.tick(app.study.schedule.on(today).first())
        val out = !System.getenv("ANOTELLY_SHOTS").isNullOrBlank()
        shot(app, "study-home", 1360, 860)
        if (!out) { coroutineContext.cancelChildren(); return@runTest }
        app.study.open = true; shot(app, "study-window", 1100, 860); shot(app, "study-phone", 400, 860, dark = true); app.study.open = false
        app.vault.engine = JvmVault(app.store, { File("none") }, 10)
        app.vault.create("1234"); app.vault.lock(ids.take(1)); advanceUntilIdle()
        shot(app, "lock-create", 800, 760) { LibraryScreen(app, PlatformActions()); androidx.compose.runtime.LaunchedEffect(Unit) { app.vault.ask = VaultState.Ask.Create {} } }
        app.vault.ask = null
        app.sync.platform = object : SyncPlatform {
            override val deviceName = "PC"; override val folderHint = "Choose the same folder on each device."; override fun folder(where: String): SyncPlace = throw SyncException("The sync folder is not there."); override fun chooseFolder(done: (String) -> Unit) = done("D:/Cloud/Anotelly")
            override fun connect(address: String, code: String) = folder(""); override fun newCode() = "K7QM-2RVX-9HTP"; override val canHost = true; override fun host(code: String, used: () -> Unit) = HostedSync(listOf("192.168.1.20")) {}
            override fun readPdf(id: String): ByteArray? = null; override fun writePdf(id: String, data: ByteArray) {}; override fun hasPdf(id: String) = false
        }
        app.sync.choose(SyncWay.Wifi); repeat(100) { advanceUntilIdle(); Thread.sleep(5) }
        shot(app, "sync-wifi", 700, 700) { DeskSkin(app) { SyncSettings(app) } }
        for (t in listOf("hi", "de")) { app.settings.updateLanguage(t); shot(app, "lang-$t", 1360, 860); shot(app, "lang-$t-phone", 400, 860) ; shot(app, "lang-$t-settings", 1000, 760) { SettingsScreen(app, PlatformActions(), "1.0", onPenTest = null) } }
        app.settings.updateLanguage("en")
        coroutineContext.cancelChildren()
    }
}
