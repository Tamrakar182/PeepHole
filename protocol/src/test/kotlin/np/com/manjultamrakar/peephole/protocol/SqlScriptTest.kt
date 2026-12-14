package np.com.manjultamrakar.peephole.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SqlScriptTest {
    private fun texts(sql: String) = SqlScript.split(sql).map { it.text }
    private fun one(sql: String) = SqlScript.split(sql).single()

    @Test
    fun splitsOnlyAtRealSemicolons() {
        assertEquals(
            listOf("INSERT INTO t VALUES ('a;''b')", "SELECT \"x;y\", [p;q], `r;s` FROM t"),
            texts("INSERT INTO t VALUES ('a;''b'); ;\n SELECT \"x;y\", [p;q], `r;s` FROM t;;"),
        )
        assertEquals(listOf("SELECT 1 -- a; b\n + 1", "SELECT /* ; */ 2"), texts("SELECT 1 -- a; b\n + 1; SELECT /* ; */ 2"))
        assertEquals(emptyList(), texts(" -- only a comment\n ; "))
    }

    @Test
    fun keepsTriggerBodiesTogether() {
        val trigger = "CREATE TEMP TRIGGER x AFTER INSERT ON t BEGIN UPDATE t SET a = CASE WHEN 1 THEN 2 END; DELETE FROM u; END"
        assertEquals(listOf(trigger, "SELECT 1"), texts("$trigger; SELECT 1;"))
    }

    @Test
    fun classifiesStatements() {
        assertTrue(one("select * from t").run { returnsRows && isReadOnly })
        assertTrue(one("WITH a AS (SELECT 1) SELECT * FROM a").isReadOnly)
        one("WITH a AS (SELECT 1) DELETE FROM t WHERE id IN a").run {
            assertFalse(isReadOnly)
            assertFalse(returnsRows)
            assertTrue(changesRows)
        }
        assertTrue(one("-- note\nUPDATE t SET a = 1e5 RETURNING id").returnsRows)
        assertTrue(one("PRAGMA user_version").run { returnsRows && !isReadOnly && !canRunInTransaction })
        assertTrue(one("COMMIT").isTransactionControl)
    }
}
