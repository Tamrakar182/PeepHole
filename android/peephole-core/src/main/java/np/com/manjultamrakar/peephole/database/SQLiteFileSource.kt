package np.com.manjultamrakar.peephole.database

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import java.io.File
import java.io.IOException

/** A database file of the app, opened through a short-lived connection of its own. */
internal class SQLiteFileSource(private val file: File) : DatabaseSource {
    override val name: String get() = file.name
    override val kind: String get() = "SQLite file"
    override val path: String get() = file.absolutePath

    override val readOnlyReason: String?
        get() = if (hasSecondSQLite) {
            // Two SQLite libraries in one process don't see each other's locks, so concurrent writes could
            // corrupt the file.
            "This app bundles its own SQLite. Register the database with PeepholeRoom.register(db) to edit it."
        } else {
            null
        }

    override val unavailableReason: String?
        get() {
            val header = header()
            return if (header.isEmpty() || String(header, 0, MAGIC.length.coerceAtMost(header.size), Charsets.ISO_8859_1) == MAGIC) {
                null
            } else {
                "Encrypted or not a SQLite database. Register it with PeepholeRoom.register(db) to inspect it."
            }
        }

    override fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T {
        unavailableReason?.let { throw IOException(it) }
        // Keeps the platform from creating android_metadata in, or reindexing, a database it doesn't own.
        var flags = SQLiteDatabase.NO_LOCALIZED_COLLATORS
        flags = flags or if (readOnlyReason != null) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
        // Without this flag the platform would try to switch a WAL database to another journal mode.
        if (isWal()) flags = flags or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        // The default error handler deletes the file when it looks corrupt. Never do that here.
        val db = SQLiteDatabase.openDatabase(path, null, flags, DatabaseErrorHandler { })
        try {
            val session = PlatformSession(db)
            if (mode != AccessMode.WRITE) return block(session)
            db.beginTransactionNonExclusive()
            try {
                return block(session).also { db.setTransactionSuccessful() }
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    private fun isWal(): Boolean = header().let { it.size > WRITE_VERSION_OFFSET && it[WRITE_VERSION_OFFSET].toInt() == 2 }

    private fun header(): ByteArray = file.inputStream().use { input ->
        val buffer = ByteArray(HEADER_BYTES)
        var n = 0
        while (n < buffer.size) {
            val read = input.read(buffer, n, buffer.size - n)
            if (read < 0) break
            n += read
        }
        buffer.copyOf(n)
    }

    private class PlatformSession(private val db: SQLiteDatabase) : DatabaseSession {
        override fun query(sql: String, args: List<Any?>, onRow: (List<Any?>) -> Boolean): List<String> =
            // rawQuery() only binds strings; a cursor factory gives access to the typed bind methods.
            db.rawQueryWithFactory({ _, driver, table, query ->
                bind(query, args)
                SQLiteCursor(driver, table, query)
            }, sql, null, "").forEachRow(onRow)

        override fun execute(sql: String, args: List<Any?>): Int = db.compileStatement(sql).use {
            bind(it, args)
            it.executeUpdateDelete()
        }

        private fun bind(program: SQLiteProgram, args: List<Any?>) = args.forEachIndexed { i, arg ->
            when (arg) {
                null -> program.bindNull(i + 1)
                is Long -> program.bindLong(i + 1, arg)
                is Double -> program.bindDouble(i + 1, arg)
                is ByteArray -> program.bindBlob(i + 1, arg)
                else -> program.bindString(i + 1, arg.toString())
            }
        }
    }

    companion object {
        private const val MAGIC = "SQLite format 3\u0000"
        private const val HEADER_BYTES = 20
        private const val WRITE_VERSION_OFFSET = 18
        private val SIDE_FILES = listOf("-journal", "-wal", "-shm", ".lck")

        private val hasSecondSQLite: Boolean by lazy {
            listOf("androidx.sqlite.driver.bundled.BundledSQLiteDriver", "io.requery.android.database.sqlite.SQLiteDatabase").any {
                try {
                    Class.forName(it, false, SQLiteFileSource::class.java.classLoader)
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }

        fun discover(context: Context): List<SQLiteFileSource> = context.databaseList()
            .filter { name -> SIDE_FILES.none { name.endsWith(it) } }
            .map { context.getDatabasePath(it) }
            .filter { it.isFile }
            .map(::SQLiteFileSource)
    }
}
