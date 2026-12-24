package app.anotelly.core.ui

import app.anotelly.core.storage.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.*
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.*

/** Settings, pens, colours and the study plan travel in a backup (docs/features/export-backup.md). */
class BackupSettingsTest {
    private fun TestScope.app(store: NoteStore = JvmStore.open(null) { 1L }) = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })

    @Test fun whatWasSetUpIsThereAfterMovingToANewDevice() = runTest {
        val a = app(); a.settings.load(); val s = a.settings
        s.updateDeskTheme(DeskTheme.Forest); s.updateShelfTools(listOf("pen", "pen:marker", "eraser")); s.addPalette("Biology", listOf(1, 2, 3)); s.updateTextSize(1.3f); s.updateContrast(true); s.saveColor(0x123456); s.updateLanguage("de"); a.library.refresh(); advanceUntilIdle()
        val out = ByteArrayOutputStream(); Backup.write(a.store, { null }, out); val b = app(); b.settings.load()
        RestorePlan.inspect(b.store, out.toByteArray().inputStream()).use { p -> assertTrue("Colours and palettes" in RestoreText.preferences(p.settingNames)); p.applyFiles(b.store, emptyMap(), true) { error("no PDF") } }; b.reloadSettings(); advanceUntilIdle()
        val n = b.settings; assertEquals(DeskTheme.Forest, n.deskTheme); assertEquals(s.shelfTools, n.shelfTools); assertEquals("Biology", n.palette.name); assertEquals(1.3f, n.textSize); assertTrue(n.strongContrast); assertEquals(s.savedColors, n.savedColors); assertEquals("de", n.language)
        a.settings.updateLanguage("en"); DeskTheme.current = DeskTheme.Desk; coroutineContext.cancelChildren()
    }

    /** A new setting must be put on one of the two lists, so none is forgotten. */
    @Test fun everySettingTravelsOrStaysForAReason() {
        val stays = setOf("brush.quality", "diag.frameTimePanel", "brush.liveDrawing", "input.fingerDraws", "input.pressureCurve", "input.pressureStrength", "ui.sidePanel", "ui.sidePanelTab", "ui.designTheme", "ui.simpleBar", // this device
            "ai", "web.history", "atlas", "handwriting.hand") // keys, and what was looked at or learned here
        for (k in AppSettings.KEYS) assertTrue(isPortableSetting(k) != (k in stays), k); for (b in app.anotelly.core.ink.PenConfig.brushIds) assertTrue(isPortableSetting(AppSettings.penKey(b)) && isPortableSetting(AppSettings.rangeKey(b)), b)
    }

    /** A backup may come from anywhere: whatever stands in it, the app opens. */
    @Test fun damagedValuesNeverStopTheApp() = runTest {
        val r = Random(7); val keys = RESTORABLE_SETTINGS + app.anotelly.core.ink.PenConfig.brushIds.flatMap { listOf(AppSettings.penKey(it), AppSettings.rangeKey(it)) }
        val nasty = listOf("", ",", "|", ";", "{", "[]", "null", "{}", "NaN", "-1", "1e99", "99999999999999999999", "a=b;c", "x,,;;||", "{\"exams\":[{}]}", "true|false", "\n\n", "1,2,3,4,5,6,7,8,9", "FFFFFFFFFFFF|a|zz", "Infinity,NaN")
        repeat(60) { round ->
            val a = app(); for (k in keys) a.store.putSetting(k, if (round < nasty.size) nasty[round] else CharArray(r.nextInt(40)) { "0123456789.,;|=:{}[]\"-abcxyzE\n ".random(r) }.concatToString())
            try { a.reloadSettings(); advanceUntilIdle(); a.settings.palette; a.settings.quickInk(true); a.settings.penConfigs.values.forEach { it.color } } catch (e: Throwable) { throw AssertionError("round $round (${nasty.getOrNull(round)})", e) }
        }
        DeskTheme.current = DeskTheme.Desk; coroutineContext.cancelChildren()
    }
}
