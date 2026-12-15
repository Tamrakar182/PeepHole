package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.database.AccessMode
import np.com.manjultamrakar.peephole.database.DatabaseInspector
import np.com.manjultamrakar.peephole.database.DatabaseSession
import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbValue
import org.junit.After
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the inspector against a real (desktop) SQLite. */
class DatabaseInspectorTest {
    private val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
    private var readOnly: String? = null
    private val inspector = DatabaseInspector { listOf(JdbcSource()) }

    @After
    fun close() = connection.close()

    private inner class JdbcSource(override val name: String = "app.db") : DatabaseSource {
        override val kind = "JDBC"
        override val path: String? = null
        override val readOnlyReason get() = readOnly

        override fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T {
            if (mode != AccessMode.WRITE) return block(JdbcSession(connection))
            connection.autoCommit = false
            try {
                return block(JdbcSession(connection)).also { connection.commit() }
            } catch (e: Exception) {
                connection.rollback()
                throw e
            } finally {
                connection.autoCommit = true
            }
        }
    }

    private class JdbcSession(private val c: Connection) : DatabaseSession {
        private fun prepare(sql: String, args: List<Any?>): PreparedStatement =
            c.prepareStatement(sql).also { s -> args.forEachIndexed { i, a -> s.setObject(i + 1, a) } }

        override fun query(sql: String, args: List<Any?>, onRow: (List<Any?>) -> Boolean): List<String> = prepare(sql, args).use { s ->
            val rs = s.executeQuery()
            val names = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
            while (rs.next()) {
                val row = names.indices.map { i -> rs.getObject(i + 1).let { if (it is Int) it.toLong() else it } }
                if (!onRow(row)) break
            }
            names
        }

        override fun execute(sql: String, args: List<Any?>): Int = prepare(sql, args).use { it.executeUpdate() }
    }

    private fun sql(sql: String, max: Int = 100) = inspector.handle(DbRequest.Execute("app.db", sql, max))
    private fun ok(sql: String, max: Int = 100) = assertIs<DbResult.Executed>(sql(sql, max).also { if (it is DbResult.Error) error(it.message) })
    private fun rows(table: String, orderBy: String? = null, desc: Boolean = false, search: String? = null, offset: Long = 0, limit: Int = 100) =
        inspector.handle(DbRequest.Rows("app.db", table, offset, limit, orderBy, desc, search)).let {
            if (it is DbResult.Error) error(it.message) else assertIs<DbResult.Rows>(it)
        }
    private fun tables() = assertIs<DbResult.Tables>(inspector.handle(DbRequest.ListTables("app.db"))).tables
    private fun text(s: String) = DbValue.Text(s)
    private fun int(n: Long) = DbValue.Integer(n)

    @Test
    fun describesSchema() {
        ok(
            """CREATE TABLE "my ""t" (id INTEGER PRIMARY KEY NOT NULL, name TEXT NOT NULL DEFAULT 'x', len INT GENERATED ALWAYS AS (length(name)));
               CREATE VIEW v AS SELECT name FROM "my ""t"; CREATE TABLE room_master_table (id INTEGER PRIMARY KEY)""",
        )
        val (mine, room, view) = tables()
        assertEquals("my \"t", mine.name)
        assertEquals(listOf("id", "name", "len"), mine.columns.map { it.name })
        assertEquals(listOf(1, 0, 0), mine.columns.map { it.primaryKey })
        assertEquals(listOf(null, "'x'", null), mine.columns.map { it.defaultValue })
        assertEquals(listOf(false, false, true), mine.columns.map { it.generated })
        assertTrue(room.isSystem && view.isView)
        assertEquals(emptyList(), rows("v").rows)
    }

    @Test
    fun editsRows() {
        ok("""CREATE TABLE "a ""b" (id INTEGER PRIMARY KEY, "na""me" TEXT NOT NULL, score REAL, data BLOB)""")
        val t = "a \"b"
        fun insert(values: Map<String, DbValue>) = inspector.handle(DbRequest.Insert("app.db", t, values))
        assertEquals(DbResult.Changed(1), insert(mapOf("na\"me" to text("it's"), "score" to DbValue.Real(1.0), "data" to DbValue.Blob("AAEC"))))
        assertEquals(DbResult.Changed(1), insert(mapOf("id" to int(9), "na\"me" to text("b"))))
        assertIs<DbResult.Error>(insert(emptyMap())) // NOT NULL

        val (first, second) = rows(t).rows
        assertEquals(listOf(int(1), text("it's"), DbValue.Real(1.0), DbValue.Blob("AAEC")), first.values)
        assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Update("app.db", t, second.key, "score", DbValue.Real(2.5))))
        assertEquals(DbValue.Real(2.5), rows(t).rows[1].values[2])
        assertIs<DbResult.Error>(inspector.handle(DbRequest.Update("app.db", t, second.key, "na\"me", DbValue.Null)))
        assertIs<DbResult.Error>(inspector.handle(DbRequest.Update("app.db", t, listOf(int(77)), "score", DbValue.Null)))

        assertEquals(DbResult.Changed(2), inspector.handle(DbRequest.Delete("app.db", t, listOf(first.key, second.key))))
        assertEquals(0, rows(t).total)
    }

    @Test
    fun addressesRowsWithoutPlainRowid() {
        ok(
            """CREATE TABLE pair (a TEXT, b INTEGER, v TEXT, PRIMARY KEY (b, a)) WITHOUT ROWID; INSERT INTO pair VALUES ('x', 1, 'one'), ('y', 1, 'two');
               CREATE TABLE shadow (rowid TEXT, v TEXT); INSERT INTO shadow VALUES ('same', '1'), ('same', '2');""",
        )
        val row = rows("pair").rows[1]
        assertEquals(listOf(int(1), text("y")), row.key)
        assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Update("app.db", "pair", row.key, "v", text("new"))))
        assertEquals(listOf(text("one"), text("new")), rows("pair").rows.map { it.values[2] })

        assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Delete("app.db", "shadow", listOf(rows("shadow").rows[0].key))))
        assertEquals(listOf(text("2")), rows("shadow").rows.map { it.values[1] })
    }

    @Test
    fun pagesSortsAndSearches() {
        ok("CREATE TABLE t (n INTEGER, s TEXT); WITH RECURSIVE c(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM c WHERE x < 25) INSERT INTO t SELECT x, 'row_' || x || '%' FROM c")
        val page = rows("t", orderBy = "n", desc = true, offset = 10, limit = 10)
        assertEquals(25, page.total)
        assertEquals((15L downTo 6L).map { int(it) }, page.rows.map { it.values[0] })
        assertEquals(1, rows("t", search = "ROW_25%").total)
        assertEquals(0, rows("t", search = "row%25").total) // wildcards are literal
        assertEquals(7, rows("t", search = "2").total - 1) // 2, 12, 20..25
    }

    @Test
    fun cutsLongValuesAndLoadsThemOnDemand() {
        val long = "é😀".repeat(200_000)
        ok("CREATE TABLE t (id INTEGER PRIMARY KEY, v)")
        inspector.handle(DbRequest.Insert("app.db", "t", mapOf("v" to text(long))))
        inspector.handle(DbRequest.Insert("app.db", "t", mapOf("v" to DbValue.Blob("A".repeat(400_000)))))
        val (textRow, blobRow) = rows("t").rows
        assertTrue(textRow.values[1].isTruncated && blobRow.values[1].isTruncated)
        assertTrue(long.startsWith((textRow.values[1] as DbValue.Text).value))
        assertEquals(DbResult.Cell(text(long)), inspector.handle(DbRequest.Cell("app.db", "t", textRow.key, "v")))
        assertEquals(DbResult.Cell(DbValue.Blob("A".repeat(400_000))), inspector.handle(DbRequest.Cell("app.db", "t", blobRow.key, "v")))
        // A value cut for display can't overwrite the real one.
        assertIs<DbResult.Error>(inspector.handle(DbRequest.Update("app.db", "t", textRow.key, "v", textRow.values[1])))
    }

    @Test
    fun runsCustomSql() {
        val r = ok("CREATE TABLE t (a, b); INSERT INTO t VALUES (1, 'x'), (2, 'y'), (3, NULL); SELECT a, a FROM t ORDER BY a;", max = 2)
        assertEquals(listOf("a", "a"), r.columns)
        assertEquals(listOf(listOf(int(1), int(1)), listOf(int(2), int(2))), r.rows.map { it.values })
        assertTrue(r.truncated && r.modified)
        assertEquals(3, r.changes)
        assertEquals(3, r.statements)

        val update = ok("UPDATE t SET b = 'z' WHERE a > 1")
        assertNull(update.columns)
        assertEquals(2, update.changes)
        assertEquals(false, ok("SELECT 1").modified)
        assertEquals(3, ok("DELETE FROM t RETURNING a", max = 1).changes)
    }

    @Test
    fun failingScriptIsRolledBack() {
        ok("CREATE TABLE t (a)")
        assertTrue("nope" in assertIs<DbResult.Error>(sql("INSERT INTO t VALUES (1); INSERT INTO nope VALUES (1)")).message)
        assertEquals(0, rows("t").total)
        assertIs<DbResult.Error>(sql("BEGIN; DELETE FROM t; COMMIT"))
        assertIs<DbResult.Error>(sql("  "))
    }

    @Test
    fun respectsReadOnlySources() {
        ok("CREATE TABLE t (a); INSERT INTO t VALUES (1)")
        readOnly = "read-only"
        assertEquals(DbResult.Error("read-only"), sql("DELETE FROM t"))
        assertEquals(DbResult.Error("read-only"), inspector.handle(DbRequest.Delete("app.db", "t", listOf(listOf(int(1))))))
        assertEquals(1, ok("SELECT * FROM t").rows.size)
    }

    @Test
    fun registeredSourcesReplaceDiscoveredOnes() {
        fun names() = assertIs<DbResult.Databases>(inspector.handle(DbRequest.ListDatabases)).databases.map { it.name }
        inspector.register(JdbcSource("app.db"))
        inspector.register(JdbcSource("other"))
        assertEquals(listOf("app.db", "other"), names())
        inspector.unregister("other")
        assertEquals(listOf("app.db"), names())
        assertIs<DbResult.Error>(inspector.handle(DbRequest.ListTables("other")))
    }
}
