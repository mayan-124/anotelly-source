package app.anotelly.core.storage

import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties

object JvmStore {
    /** Opens (creating if needed) a store in [dbPath], or an in-memory store when null. */
    fun open(dbPath: String?, clock: () -> Long = systemClock): NoteStore {
        val url = if (dbPath == null) JdbcSqliteDriver.IN_MEMORY else "jdbc:sqlite:$dbPath"
        val driver = JdbcSqliteDriver(url, Properties().apply { put("secure_delete", "true") }, AnotellyDb.Schema)
        return NoteStore(driver, clock)
    }
}
