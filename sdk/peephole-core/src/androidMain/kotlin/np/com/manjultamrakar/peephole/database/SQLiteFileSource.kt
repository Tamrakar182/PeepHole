package np.com.manjultamrakar.peephole.database

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import java.io.File
import java.io.IOException

internal class SQLiteFileSource(private val file: File, private val isFlutterFile: Boolean = false) : DatabaseSource {
    override val name: String get() = file.name
    override val kind: String get() = "SQLite file"
    override val path: String get() = file.absolutePath

    override val readOnlyReason: String?
        get() = when {
            hasSecondSQLite -> "This app bundles its own SQLite. Register the database with PeepholeRoom.register(db) to edit it."
            isFlutterFile || hasFlutterSQLite -> "This app may use a SQLite library of its own for this file, so editing it here could corrupt it."
            else -> null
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
        var flags = SQLiteDatabase.NO_LOCALIZED_COLLATORS
        flags = flags or if (readOnlyReason != null) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
        if (isWal()) flags = flags or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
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

    private fun isSQLite(): Boolean = try {
        String(header(), Charsets.ISO_8859_1).startsWith(MAGIC)
    } catch (_: IOException) {
        false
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
            listOf("androidx.sqlite.driver.bundled.BundledSQLiteDriver", "io.requery.android.database.sqlite.SQLiteDatabase").any(::exists)
        }

        private val hasFlutterSQLite: Boolean by lazy { exists("eu.simonbinder.sqlite3_flutter_libs.Sqlite3FlutterLibsPlugin") }

        private fun exists(className: String) = try {
            Class.forName(className, false, SQLiteFileSource::class.java.classLoader)
            true
        } catch (_: Throwable) {
            false
        }

        fun discover(context: Context): List<SQLiteFileSource> = context.databaseList()
            .filter { name -> SIDE_FILES.none { name.endsWith(it) } }
            .map { context.getDatabasePath(it) }
            .filter { it.isFile }
            .map { SQLiteFileSource(it) }
            .let { found -> found + flutterFiles(File(context.applicationInfo.dataDir)).filter { new -> found.none { it.name == new.name } } }

        internal fun flutterFiles(dataDir: File): List<SQLiteFileSource> {
            val documents = File(dataDir, "app_flutter")
            if (!documents.isDirectory) return emptyList()
            return listOf(documents, File(dataDir, "files")).flatMap { it.listFiles().orEmpty().toList() }
                .filter { file -> file.isFile && SIDE_FILES.none { file.name.endsWith(it) } }
                .map { SQLiteFileSource(it, isFlutterFile = true) }
                .filter { it.isSQLite() }
                .distinctBy { it.name }
        }
    }
}
