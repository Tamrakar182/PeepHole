package np.com.manjultamrakar.peephole.room

import androidx.room.PooledConnection
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import np.com.manjultamrakar.peephole.database.AccessMode
import np.com.manjultamrakar.peephole.database.DatabaseSession
import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.database.forEachRow
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext

/** Null when Room uses a `SQLiteDriver` (Room 2.7+) instead of the support library. */
internal fun RoomDatabase.openHelperOrNull(): SupportSQLiteOpenHelper? = try {
    openHelper
} catch (_: IllegalStateException) {
    null
}

internal class RoomSource(private val database: RoomDatabase, override val name: String) : DatabaseSource {
    override val kind: String get() = "Room"

    @Volatile
    private var knownPath: String? = null

    override val path: String?
        get() {
            // Listing databases shouldn't open one that the app hasn't opened yet. With a driver Room never
            // reports isOpen, and the path is needed to recognize the file, so that case has to open it.
            if (knownPath == null && (database.isOpen || database.openHelperOrNull() == null)) {
                try {
                    use(AccessMode.READ) { db ->
                        db.query("PRAGMA database_list") { (_, schema, file) ->
                            if (schema == "main") knownPath = (file as String?)?.takeIf { it.isNotEmpty() }
                            true
                        }
                    }
                } catch (_: Exception) {
                    // E.g. closed, or a failing migration; opening it reports the reason.
                }
            }
            return knownPath
        }

    override fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T {
        val helper = database.openHelperOrNull()
        val result = if (helper != null) useSupport(helper.writableDatabase, mode, block) else useDriver(mode, block)
        // Room's triggers recorded which tables changed; this makes it re-run the observed queries.
        if (mode != AccessMode.READ) database.invalidationTracker.refreshVersionsAsync()
        return result
    }

    private fun <T> useSupport(db: SupportSQLiteDatabase, mode: AccessMode, block: (DatabaseSession) -> T): T {
        val session = SupportSession(db)
        if (mode != AccessMode.WRITE) return block(session)
        db.beginTransactionNonExclusive()
        try {
            return block(session).also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    private fun <T> useDriver(mode: AccessMode, block: (DatabaseSession) -> T): T = runBlocking {
        database.useWriterConnection { connection ->
            // Room only accepts calls on a connection from the coroutine context that acquired it.
            if (mode == AccessMode.WRITE) {
                connection.immediateTransaction { block(DriverSession(this, currentCoroutineContext())) }
            } else {
                block(DriverSession(connection, currentCoroutineContext()))
            }
        }
    }

    private class SupportSession(private val db: SupportSQLiteDatabase) : DatabaseSession {
        override fun query(sql: String, args: List<Any?>, onRow: (List<Any?>) -> Boolean): List<String> =
            db.query(sql, args.toTypedArray()).forEachRow(onRow)

        override fun execute(sql: String, args: List<Any?>): Int = db.compileStatement(sql).use { s ->
            args.forEachIndexed { i, arg ->
                when (arg) {
                    null -> s.bindNull(i + 1)
                    is Long -> s.bindLong(i + 1, arg)
                    is Double -> s.bindDouble(i + 1, arg)
                    is ByteArray -> s.bindBlob(i + 1, arg)
                    else -> s.bindString(i + 1, arg.toString())
                }
            }
            s.executeUpdateDelete()
        }
    }

    private class DriverSession(private val connection: PooledConnection, context: CoroutineContext) : DatabaseSession {
        private val context = context.minusKey(Job).minusKey(ContinuationInterceptor)

        override fun query(sql: String, args: List<Any?>, onRow: (List<Any?>) -> Boolean): List<String> = runBlocking(context) {
            connection.usePrepared(sql) { s ->
                bind(s, args)
                val names = s.getColumnNames()
                while (s.step()) if (!onRow(List(names.size) { value(s, it) })) break
                names
            }
        }

        override fun execute(sql: String, args: List<Any?>): Int = runBlocking(context) {
            connection.usePrepared(sql) { s ->
                bind(s, args)
                s.step()
            }
            connection.usePrepared("SELECT changes()") { s ->
                s.step()
                s.getLong(0).toInt()
            }
        }

        private fun bind(s: SQLiteStatement, args: List<Any?>) = args.forEachIndexed { i, arg ->
            when (arg) {
                null -> s.bindNull(i + 1)
                is Long -> s.bindLong(i + 1, arg)
                is Double -> s.bindDouble(i + 1, arg)
                is ByteArray -> s.bindBlob(i + 1, arg)
                else -> s.bindText(i + 1, arg.toString())
            }
        }

        private fun value(s: SQLiteStatement, i: Int): Any? = when (s.getColumnType(i)) {
            SQLITE_DATA_NULL -> null
            SQLITE_DATA_INTEGER -> s.getLong(i)
            SQLITE_DATA_FLOAT -> s.getDouble(i)
            SQLITE_DATA_BLOB -> s.getBlob(i)
            else -> s.getText(i)
        }
    }
}
