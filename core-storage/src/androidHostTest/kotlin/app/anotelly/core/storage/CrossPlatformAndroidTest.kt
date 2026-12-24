package app.anotelly.core.storage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.anotelly.core.storage.db.AnotellyDb
import java.util.Properties
import kotlin.test.Test

/**
 * The Android build of the notebook code (core-model and core-storage compiled for Android, as
 * the Android app ships them) run on the host JVM. Only the SQLite driver differs from the app:
 * Android's driver needs a device, so this uses the JDBC driver over the same schema.
 */
actual fun testDriver(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), AnotellyDb.Schema)

/** Android side of the cross-platform file test: writes `android-made.anote`, reads the desktop one. */
class CrossPlatformAndroidTest {
    private val checks = CrossPlatformChecks(platform = "android")

    @Test
    fun writesTheAndroidFixture() = checks.writeOwnFixture(CrossPlatformFixture.ANDROID_FILE)

    @Test
    fun opensADesktopMadeNotebook() = checks.readOtherFixture(CrossPlatformFixture.DESKTOP_FILE)

    @Test
    fun opensADesktopMadeBackup() = checks.readOtherBackup("desktop-made-backup.zip")

    @Test
    fun writesTheAndroidBackup() = checks.writeOwnBackup("android-made-backup.zip")
}
