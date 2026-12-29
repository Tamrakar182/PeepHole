@file:OptIn(ExperimentalForeignApi::class)

package np.com.manjultamrakar.peephole

import kotlinx.cinterop.ExperimentalForeignApi
import np.com.manjultamrakar.peephole.database.AppleDatabases
import np.com.manjultamrakar.peephole.database.DatabaseInspector
import np.com.manjultamrakar.peephole.database.SystemSQLite
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbValue
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppleDatabasesTest {
    private val home = NSTemporaryDirectory().trimEnd('/') + "/" + NSUUID().UUIDString
    private val databases = AppleDatabases(home)
    private val inspector = DatabaseInspector(databases::discover)

    @BeforeTest
    fun createFolders() = listOf("Documents/a", "Documents/b", "Library/Application Support", "Library/Caches", "Shared").forEach {
        NSFileManager.defaultManager.createDirectoryAtPath("$home/$it", true, null, null)
    }

    @AfterTest
    fun cleanUp() {
        NSFileManager.defaultManager.removeItemAtPath(home, null)
    }

    private fun write(path: String, text: String) {
        val file = fopen("$home/$path", "w")
        fputs(text, file)
        fclose(file)
    }

    private fun create(path: String, vararg sql: String) {
        write(path, "")
        SystemSQLite.connect("$home/$path", readOnly = false) { db -> sql.forEach { db.query(it) { true } } }
    }

    private fun list(): List<DbInfo> = assertIs<DbResult.Databases>(inspector.handle(DbRequest.ListDatabases)).databases

    private fun run(database: String, sql: String) = inspector.handle(DbRequest.Execute(database, sql, 100))

    @Test
    fun findsOnlyTheDatabasesOfTheApp() {
        create("Documents/a/notes.db", "CREATE TABLE t (a)")
        create("Documents/b/notes.db", "CREATE TABLE t (a)")
        create("Library/Application Support/plain", "CREATE TABLE t (a)")
        create("Library/Caches/Cache.db", "CREATE TABLE t (a)")
        create("Shared/group.sqlite", "CREATE TABLE t (a)")
        write("Documents/photo.bin", "x".repeat(1024))
        write("Documents/encrypted.sqlite", "x".repeat(4096))
        assertEquals(listOf("a/notes.db", "b/notes.db", "encrypted.sqlite", "plain"), list().map { it.name })
        assertNotNull(list().single { it.name == "encrypted.sqlite" }.unavailableReason)
        assertIs<DbResult.Error>(inspector.handle(DbRequest.ListTables("encrypted.sqlite")))

        databases.add("$home/Shared/group.sqlite")
        databases.add("$home/Shared/missing.sqlite")
        databases.add("$home/Documents/a/notes.db")
        assertEquals(listOf("a/notes.db", "b/notes.db", "encrypted.sqlite", "group.sqlite", "plain"), list().map { it.name })
    }

    @Test
    fun sharesAFileTheAppHasOpen() {
        for (mode in listOf("wal", "delete")) {
            val name = "$mode.db"
            create("Documents/$name", "PRAGMA journal_mode = $mode", "CREATE TABLE t (id INTEGER PRIMARY KEY, v)")
            SystemSQLite.connect("$home/Documents/$name", readOnly = false) { app ->
                app.execute("INSERT INTO t (v) VALUES (?)", listOf("from app é😀"))
                val values = listOf(DbValue.Real(1.5), DbValue.Integer(Long.MAX_VALUE), DbValue.Blob("AAEC"), DbValue.Text(""), DbValue.Null)
                values.forEach { assertEquals(DbResult.Changed(1), inspector.handle(DbRequest.Insert(name, "t", mapOf("v" to it)))) }
                val rows = assertIs<DbResult.Rows>(inspector.handle(DbRequest.Rows(name, "t", 0, 10))).rows
                assertEquals(listOf(DbValue.Text("from app é😀")) + values, rows.map { it.values[1] })
                app.query("SELECT ?, ?", listOf(ByteArray(0), "")) { (blob, text) ->
                    assertEquals(0, assertIs<ByteArray>(blob).size)
                    assertEquals<Any?>("", text)
                    true
                }
                assertEquals(1, app.execute("UPDATE t SET v = 1 WHERE id = 2"))
                app.query("PRAGMA journal_mode") { assertEquals<Any?>(mode, it[0]).let { true } }
            }
            assertNull(list().single { it.name == name }.readOnlyReason)
        }
    }

    @Test
    fun rollsBackAFailingScript() {
        create("Documents/app.db", "CREATE TABLE t (a)")
        assertTrue("nope" in assertIs<DbResult.Error>(run("app.db", "INSERT INTO t VALUES (1); INSERT INTO nope VALUES (1)")).message)
        assertEquals(0, assertIs<DbResult.Rows>(inspector.handle(DbRequest.Rows("app.db", "t", 0, 10))).total)
        assertEquals(2, assertIs<DbResult.Executed>(run("app.db", "INSERT INTO t VALUES (1), (2)")).changes)
        assertIs<DbResult.Executed>(run("app.db", "VACUUM"))
    }

    @Test
    fun neverChangesACoreDataStore() {
        create(
            "Library/Application Support/default.store",
            "CREATE TABLE ZTRIP (Z_PK INTEGER PRIMARY KEY, ZNAME VARCHAR)", "CREATE TABLE Z_METADATA (Z_VERSION INTEGER)", "INSERT INTO ZTRIP VALUES (1, 'Pokhara')",
        )
        assertEquals("SwiftData / Core Data", list().single().kind)
        assertNotNull(list().single().readOnlyReason)
        val tables = assertIs<DbResult.Tables>(inspector.handle(DbRequest.ListTables("default.store"))).tables
        assertEquals(listOf("Z_METADATA" to true, "ZTRIP" to false), tables.map { it.name to it.isSystem })
        assertIs<DbResult.Error>(run("default.store", "DELETE FROM ZTRIP"))
        run("default.store", "PRAGMA user_version = 7")
        assertEquals(listOf(DbValue.Integer(0)), assertIs<DbResult.Executed>(run("default.store", "PRAGMA user_version")).rows[0].values)
        assertEquals(DbValue.Text("Pokhara"), assertIs<DbResult.Executed>(run("default.store", "SELECT ZNAME FROM ZTRIP")).rows[0].values[0])
    }
}
