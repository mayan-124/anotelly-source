package app.anotelly.core.storage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.anotelly.core.storage.db.AnotellyDb
import java.util.Properties
import kotlin.test.Test

actual fun testDriver(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), AnotellyDb.Schema)

/**
 * Desktop (JVM build, as used by the Windows app) side of the cross-platform file test: writes
 * `desktop-made.anote` and reads the Android-made notebook. See [CrossPlatformChecks].
 */
class CrossPlatformJvmTest {
    private val checks = CrossPlatformChecks(platform = "desktop")

    @Test
    fun writesTheDesktopFixture() = checks.writeOwnFixture(CrossPlatformFixture.DESKTOP_FILE)

    @Test
    fun opensAnAndroidMadeNotebook() = checks.readOtherFixture(CrossPlatformFixture.ANDROID_FILE)

    @Test
    fun opensAnAndroidMadeBackup() = checks.readOtherBackup("android-made-backup.zip")

    @Test
    fun writesTheDesktopBackup() = checks.writeOwnBackup("desktop-made-backup.zip")
}
