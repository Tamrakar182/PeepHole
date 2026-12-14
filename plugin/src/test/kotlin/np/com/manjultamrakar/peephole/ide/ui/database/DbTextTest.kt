package np.com.manjultamrakar.peephole.ide.ui.database

import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DbTextTest {
    private fun parse(text: String, type: String, previous: DbValue? = null) = DbText.parse(text, DbColumn("c", type), previous)

    @Test
    fun parsesByColumnType() {
        assertEquals(DbValue.Integer(42), parse(" 42 ", "INTEGER"))
        assertEquals(DbValue.Integer(1), parse("true", "BOOLEAN_INT"))
        assertEquals(DbValue.Text(" 42 "), parse(" 42 ", "TEXT"))
        assertEquals(DbValue.Real(3.0), parse("3", "REAL"))
        assertEquals(DbValue.Text("2024-01-01"), parse("2024-01-01", "DATETIME"))
        assertEquals(DbValue.Blob("AAH/"), parse("0x00 01 ff", "BLOB"))
        assertEquals(DbValue.Integer(5), parse("5", ""))
        assertFailsWith<IllegalArgumentException> { parse("abc", "INTEGER") }
        assertFailsWith<IllegalArgumentException> { parse("NaN", "REAL") }
        assertFailsWith<IllegalArgumentException> { parse("xyz", "BLOB") }
    }

    @Test
    fun keepsTextWhereTextAlreadyIs() {
        assertEquals(DbValue.Text("7"), parse("7", "", DbValue.Text("6")))
        assertEquals(DbValue.Text("{\"a\":1}"), parse("{\"a\":1}", "BLOB", DbValue.Text("{}")))
    }

    @Test
    fun recognizesJson() {
        assertTrue(DbText.isJson(DbValue.Text(" {\"a\":1} ")))
        assertTrue(DbText.isJson(DbValue.Text("[{\"a\":", truncated = true)))
        assertFalse(DbText.isJson(DbValue.Text("[note] hello")))
        assertFalse(DbText.isJson(DbValue.Text("[note] hello", truncated = false)))
        assertFalse(DbText.isJson(DbValue.Text("42")))
        assertFalse(DbText.isJson(DbValue.Integer(1)))
    }

    @Test
    fun copiesRows() {
        val columns = listOf("id", "na\"me", "cfg", "id")
        val row = DbRow(emptyList(), listOf(DbValue.Integer(1), DbValue.Text("it's, ok"), DbValue.Text("{\"v\":1.0}"), DbValue.Null))
        assertEquals(
            """
            {
              "id": 1,
              "na\"me": "it's, ok",
              "cfg": {
                "v": 1.0
              },
              "id (2)": null
            }
            """.trimIndent(),
            DbText.toJson(columns, listOf(row)),
        )
        assertTrue(DbText.toJson(columns, listOf(row, row)).startsWith("["))
        assertEquals("id,\"na\"\"me\",cfg,id\n1,\"it's, ok\",\"{\"\"v\"\":1.0}\",", DbText.toCsv(columns, listOf(row)))
        assertEquals(
            "INSERT INTO \"t\" (\"a\", \"b\", \"c\") VALUES ('it''s', X'0001', 1.5);",
            DbText.toInserts("t", listOf("a", "b", "c"), listOf(DbRow(emptyList(), listOf(DbValue.Text("it's"), DbValue.Blob("AAE="), DbValue.Real(1.5))))),
        )
    }
}
