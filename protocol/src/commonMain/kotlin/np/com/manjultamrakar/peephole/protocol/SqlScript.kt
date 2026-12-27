package np.com.manjultamrakar.peephole.protocol

data class SqlStatement(
    val text: String,
    val verb: String,
    val returnsRows: Boolean,
) {
    val isReadOnly: Boolean get() = verb in READ_VERBS
    val changesRows: Boolean get() = verb in DML_VERBS
    val canRunInTransaction: Boolean get() = verb !in NO_TRANSACTION_VERBS
    val isTransactionControl: Boolean get() = verb in TRANSACTION_VERBS

    private companion object {
        val READ_VERBS = setOf("SELECT", "VALUES", "EXPLAIN")
        val DML_VERBS = setOf("INSERT", "UPDATE", "DELETE", "REPLACE")
        val NO_TRANSACTION_VERBS = setOf("VACUUM", "PRAGMA", "ATTACH", "DETACH")
        val TRANSACTION_VERBS = setOf("BEGIN", "COMMIT", "END", "ROLLBACK", "SAVEPOINT", "RELEASE")
    }
}

object SqlScript {

    fun split(sql: String): List<SqlStatement> {
        val out = ArrayList<SqlStatement>()
        var start = 0
        val words = ArrayList<String>()
        var hasTokens = false
        var parens = 0
        var caseDepth = 0
        var triggerEnded = false

        fun isTrigger() = words.firstOrNull() == "CREATE" && words.take(3).contains("TRIGGER")

        fun finish(end: Int) {
            if (hasTokens) out += describe(sql.substring(start, end).trim(), words)
            start = end + 1
            words.clear()
            hasTokens = false
            parens = 0
            caseDepth = 0
            triggerEnded = false
        }

        var i = 0
        while (i < sql.length) {
            val c = sql[i]
            when {
                c.isWhitespace() -> i++
                sql.startsWith("--", i) -> i = sql.indexOf('\n', i).let { if (it < 0) sql.length else it + 1 }
                sql.startsWith("/*", i) -> i = sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 }
                c == '\'' || c == '"' || c == '`' || c == '[' -> {
                    hasTokens = true
                    val close = if (c == '[') ']' else c
                    i = sql.indexOf(close, i + 1).let { if (it < 0) sql.length else it + 1 }
                }
                c == ';' -> {
                    if (isTrigger() && !triggerEnded) i++ else {
                        finish(i)
                        i++
                    }
                }
                c.isLetter() || c == '_' -> {
                    hasTokens = true
                    val from = i
                    while (i < sql.length && (sql[i].isLetterOrDigit() || sql[i] == '_' || sql[i] == '$')) i++
                    val word = sql.substring(from, i).uppercase()
                    if (parens == 0) words += word
                    if (word == "CASE") caseDepth++
                    if (word == "END") if (caseDepth > 0) caseDepth-- else triggerEnded = true
                }
                else -> {
                    hasTokens = true
                    if (c == '(') parens++
                    if (c == ')') parens--
                    if (c.isDigit()) while (i + 1 < sql.length && sql[i + 1].isLetterOrDigit()) i++
                    i++
                }
            }
        }
        finish(sql.length)
        return out
    }

    private fun describe(text: String, words: List<String>): SqlStatement {
        var verb = words.firstOrNull() ?: ""
        if (verb == "WITH") verb = words.firstOrNull { it in MAIN_VERBS } ?: verb
        val returnsRows = when (verb) {
            "SELECT", "VALUES", "EXPLAIN", "PRAGMA" -> true
            "INSERT", "UPDATE", "DELETE", "REPLACE" -> "RETURNING" in words
            else -> false
        }
        return SqlStatement(text, verb, returnsRows)
    }

    private val MAIN_VERBS = setOf("SELECT", "VALUES", "INSERT", "UPDATE", "DELETE", "REPLACE")
}
