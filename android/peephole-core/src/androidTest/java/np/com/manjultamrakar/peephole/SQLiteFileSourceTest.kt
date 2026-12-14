package np.com.manjultamrakar.peephole

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import np.com.manjultamrakar.peephole.database.DatabaseInspector
import np.com.manjultamrakar.peephole.database.SQLiteFileSource
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbValue
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The platform's SQLite, used alongside a connection held by the app. */
class SQLiteFileSourceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val inspector = DatabaseInspector { SQLiteFileSource.discover(context) }

    @After
    fun cleanUp() {
        context.databaseList().forEach { context.deleteDatabase(it) }
    }

    private fun open(wal: Boolean) =
        context.openOrCreateDatabase(FILE, if (wal) Context.MODE_ENABLE_WRITE_AHEAD_LOGGING else Context.MODE_PRIVATE, null)

    private fun journalMode(db: SQLiteDatabase) = db.rawQuery("PRAGMA journal_mode", null).use { it.moveToFirst(); it.getString(0).lowercase() }

    private fun sql(sql: String): DbResult.Executed = when (val r = inspector.handle(DbRequest.Execute(FILE, sql, 1000))) {
        is DbResult.Executed -> r
        else -> throw AssertionError(r.toString())
    }

    @Test
    fun sharesTheFileWithTheApp() {
        for (wal in listOf(true, false)) {
            open(wal).use { app ->
                app.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY, v)")
                app.execSQL("INSERT INTO t (v) VALUES ('from app')")
                val mode = journalMode(app)
                assertEquals(wal, mode == "wal")

                assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Insert(FILE, "t", mapOf("v" to DbValue.Real(1.0)))))
                val rows = (inspector.handle(DbRequest.Rows(FILE, "t", 0, 10)) as DbResult.Rows).rows
                assertEquals(listOf(DbValue.Text("from app"), DbValue.Real(1.0)), rows.map { it.values[1] })
                app.rawQuery("SELECT COUNT(*) FROM t", null).use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }

                assertEquals("the journal mode must survive", mode, journalMode(app))
                assertEquals(listOf(FILE), (inspector.handle(DbRequest.ListDatabases) as DbResult.Databases).databases.map { it.name })
            }
            context.deleteDatabase(FILE)
        }
    }

    @Test
    fun handlesValuesLargerThanACursorWindow() {
        open(true).use { it.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY, v)") }
        val big = "0123456789".repeat(400_000)
        repeat(3) { sql("INSERT INTO t (v) SELECT replace(printf('%400000d', 0), ' ', '') ") }
        assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Insert(FILE, "t", mapOf("v" to DbValue.Text(big)))))
        val rows = (inspector.handle(DbRequest.Rows(FILE, "t", 0, 10)) as DbResult.Rows).rows
        assertEquals(4, rows.size)
        assertTrue(rows[3].values[1].isTruncated)
        assertEquals(DbResult.Cell(DbValue.Text(big)), inspector.handle(DbRequest.Cell(FILE, "t", rows[3].key, "v")))
    }

    @Test
    fun runsEveryKindOfStatement() {
        open(true).close()
        assertEquals(2, sql("CREATE TABLE t (a); INSERT INTO t VALUES (1), (2)").changes)
        assertEquals(1, sql("UPDATE t SET a = 5 WHERE a = 1").changes)
        assertEquals("a", sql("PRAGMA table_info(t)").rows[0].values[1].let { (it as DbValue.Text).value })
        sql("PRAGMA user_version = 7")
        assertEquals(listOf(DbValue.Integer(7)), sql("PRAGMA user_version").rows[0].values)
        sql("VACUUM")
    }

    @Test
    fun returningClauseChangesRowsOnce() {
        assumeTrue(Build.VERSION.SDK_INT >= 34) // SQLite 3.35+
        open(true).close()
        sql("CREATE TABLE t (id INTEGER PRIMARY KEY, a)")
        assertEquals(1, sql("INSERT INTO t (a) VALUES ('x') RETURNING id").rows.size)
        assertEquals(listOf(DbValue.Integer(1)), sql("SELECT COUNT(*) FROM t").rows[0].values)
    }

    @Test
    fun neverTouchesUnreadableFiles() {
        val encrypted = ByteArray(8192) { (it * 31 + 7).toByte() }
        val file = context.getDatabasePath(FILE)
        file.parentFile!!.mkdirs()
        file.writeBytes(encrypted)
        val info = (inspector.handle(DbRequest.ListDatabases) as DbResult.Databases).databases.single()
        assertNotNull(info.unavailableReason)
        assertNull(info.readOnlyReason)
        assertTrue(inspector.handle(DbRequest.ListTables(FILE)) is DbResult.Error)

        // A valid header followed by garbage reaches SQLite, whose default handler would delete the file.
        val corrupt = "SQLite format 3\u0000".toByteArray() + encrypted.drop(16)
        file.writeBytes(corrupt)
        assertTrue(inspector.handle(DbRequest.ListTables(FILE)) is DbResult.Error)
        assertTrue(file.exists())
        assertArrayEquals(corrupt, file.readBytes())
    }

    private companion object {
        const val FILE = "file-source-test.db"
    }
}
