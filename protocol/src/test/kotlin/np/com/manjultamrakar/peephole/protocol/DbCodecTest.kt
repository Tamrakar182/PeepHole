package np.com.manjultamrakar.peephole.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DbCodecTest {
    private val values = listOf(
        DbValue.Null, DbValue.Integer(Long.MIN_VALUE), DbValue.Integer(1), DbValue.Real(1.0), DbValue.Real(Double.POSITIVE_INFINITY),
        DbValue.Text("{\"a\":\n\"é 😀\"}"), DbValue.Text("", truncated = true), DbValue.Blob("AAEC"), DbValue.Blob("AA==", truncated = true),
    )

    @Test
    fun requestsRoundTrip() {
        val key = listOf(DbValue.Integer(7), DbValue.Text("k"))
        listOf(
            DbRequest.ListDatabases,
            DbRequest.ListTables("app.db"),
            DbRequest.Rows("app.db", "users", 100, 50, "name", true, "ann"),
            DbRequest.Rows("app.db", "users", 0, 50),
            DbRequest.Cell("app.db", "users", key, "bio"),
            DbRequest.Insert("app.db", "users", mapOf("a" to DbValue.Null, "b" to DbValue.Real(2.5))),
            DbRequest.Insert("app.db", "users", emptyMap()),
            DbRequest.Delete("app.db", "users", listOf(key, key)),
            DbRequest.Execute("app.db", "SELECT 1;\nSELECT 2", 500),
        ).plus(values.map { DbRequest.Update("app.db", "users", key, "bio", it) }).forEach {
            val line = DbCodec.encodeRequest(9, it)
            assertFalse('\n' in line)
            assertEquals(9L to it, DbCodec.decodeRequest(line))
        }
    }

    @Test
    fun resultsRoundTrip() {
        val rows = listOf(DbRow(listOf(DbValue.Integer(1)), values), DbRow(emptyList(), emptyList()))
        listOf(
            DbResult.Databases(listOf(DbInfo("a", "Room", "/a", 10, "ro", "enc"), DbInfo("b", "Room"))),
            DbResult.Tables(listOf(DbTable("t", false, listOf(DbColumn("id", "INTEGER", true, "0", 1, true)), "CREATE", true), DbTable("v", true, emptyList(), null))),
            DbResult.Rows(rows, 2),
            DbResult.Cell(DbValue.Null),
            DbResult.Changed(3),
            DbResult.Executed(listOf("a", "a"), rows, true, 2, 1, 5, true),
            DbResult.Executed(null, emptyList(), false, 1, 0, 0, false),
            DbResult.Error("no such table: x"),
        ).forEach {
            val line = DbCodec.encodeResult(3, it)
            assertFalse('\n' in line)
            assertEquals(3L to it, DbCodec.decodeResult(Json.parse(line) as Map<*, *>))
        }
    }

    @Test
    fun toleratesOtherVersions() {
        // Peers without database support skip the line.
        assertNull(EventCodec.decode(DbCodec.encodeResult(1, DbResult.Changed(1))))
        assertNull(DbCodec.decodeRequest("{\"t\":\"other\",\"id\":1}"))
        assertNull(DbCodec.decodeRequest("garbage"))
        // An unknown operation still yields the id, so that it can be answered.
        assertEquals(4L to null, DbCodec.decodeRequest("{\"t\":\"db_request\",\"id\":4,\"op\":\"future\"}"))
    }
}
