package app.anotelly.core.storage

import android.content.Context
import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object AndroidStore {
    const val DB_NAME = "anotelly.db"

    fun open(context: Context, clock: () -> Long = systemClock): NoteStore =
        NoteStore(AndroidSqliteDriver(AnotellyDb.Schema, context.applicationContext, DB_NAME, callback = Careful), clock)

    /** Deleted rows are overwritten, so a locked notebook leaves nothing readable in the file. */
    private object Careful : AndroidSqliteDriver.Callback(AnotellyDb.Schema) {
        override fun onConfigure(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            super.onConfigure(db)
            db.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
        }
    }

    /**
     * Opens a separate scratch store in the database [name] (an absolute path works), with its driver
     * wrapped by [wrap]. For the debug-only measurements (docs/features/big-notebooks.md); the app does not use it.
     */
    fun openScratch(context: Context, name: String, wrap: (SqlDriver) -> SqlDriver, clock: () -> Long = systemClock): NoteStore =
        NoteStore(wrap(AndroidSqliteDriver(AnotellyDb.Schema, context.applicationContext, name)), clock)
}
