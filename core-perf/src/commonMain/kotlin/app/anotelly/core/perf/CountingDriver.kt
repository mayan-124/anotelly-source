package app.anotelly.core.perf

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

/** Bytes and statements handed to SQLite by writes (INSERT, UPDATE, DELETE) since the last [reset]. */
class WriteCounter {
    var bytes = 0L
        private set
    var statements = 0
        private set

    fun reset() { bytes = 0L; statements = 0 }
    internal fun add(n: Int) { bytes += n }
    internal fun statement() { statements++ }
}

/**
 * Wraps a driver and counts the size of every value bound into a write statement (text by length,
 * blobs by bytes, numbers as 8). That is the data the app asks the database to store: the file's
 * own page overhead and journal come on top and are reported separately as file sizes.
 */
class CountingDriver(private val inner: SqlDriver, val counter: WriteCounter) : SqlDriver by inner {
    override fun execute(identifier: Int?, sql: String, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?): QueryResult<Long> {
        counter.statement()
        val wrapped: (SqlPreparedStatement.() -> Unit)? = binders?.let { b ->
            { b(CountingStatement(this, counter)) }
        }
        return inner.execute(identifier, sql, parameters, wrapped)
    }
}

private class CountingStatement(private val d: SqlPreparedStatement, private val c: WriteCounter) : SqlPreparedStatement by d {
    override fun bindBytes(index: Int, bytes: ByteArray?) { c.add(bytes?.size ?: 0); d.bindBytes(index, bytes) }
    override fun bindString(index: Int, string: String?) { c.add(string?.length ?: 0); d.bindString(index, string) }
    override fun bindLong(index: Int, long: Long?) { c.add(8); d.bindLong(index, long) }
    override fun bindDouble(index: Int, double: Double?) { c.add(8); d.bindDouble(index, double) }
    override fun bindBoolean(index: Int, boolean: Boolean?) { c.add(1); d.bindBoolean(index, boolean) }
}
