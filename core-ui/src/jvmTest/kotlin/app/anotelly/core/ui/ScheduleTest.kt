package app.anotelly.core.ui

import app.anotelly.core.storage.*
import java.io.*
import kotlin.test.*

class ScheduleTest {
    @Test fun backupAgeUsesOnlySuccessfulWritesAndRemindsAfterSevenDays() {
        val day = 86_400_000L
        val db = JvmStore.open(null) { day }
        assertEquals("Last backup: no date recorded", backupAge(db.lastBackupTime(), day))
        db.putSetting("auto.last", day.toString())
        assertEquals("Last backup: today", backupAge(db.lastBackupTime(), day))
        assertEquals("Last backup: 1 day ago", backupAge(day, day * 2))
        assertEquals("Last backup: 7 days ago", backupAge(day, day * 8))
        assertTrue(backupAge(day, day * 8 + 1).contains("Consider"))
        db.putSetting("auto.folder", "dummy")
        db.runSchedule(day * 9) { _, _, _ -> throw IOException("no space") }
        assertEquals(day, db.lastBackupTime())
        db.runSchedule(day * 9) { _, _, _ -> }
        db.putSetting("auto.last", "0")
        assertEquals(day * 9, db.lastBackupTime())
    }

    @Test fun optInDailyRetryWeeklyAndNeverExportPath() {
        val db = JvmStore.open(null) { 1L }
        val day = 86_400_000L
        assertNull(db.runSchedule(day) { _, _, _ -> fail() })
        db.putSetting("auto.folder", "dummy")
        var copies = 0
        fun run(time: Long) = db.runSchedule(time) { _, _, keep -> assertEquals(7, keep); copies++ }
        run(day)
        assertNull(run(day + 1))
        db.putSetting("auto.days", "7")
        assertNull(run(2 * day))
        assertTrue(db.runSchedule(8 * day) { _, _, _ -> throw IOException("no space") }!!.contains("failed"))
        run(8 * day)
        assertEquals(2, copies)
    }
}
