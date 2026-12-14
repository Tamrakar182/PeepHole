package np.com.manjultamrakar.peephole.ide.ui.database

import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.Json

/** Conversions between database values and text, for display, editing and the clipboard. */
internal object DbText {
    private const val DISPLAY_LIMIT = 300

    /** One line for a table cell. */
    fun display(v: DbValue): String = when (v) {
        DbValue.Null -> "NULL"
        is DbValue.Blob -> "BLOB " + hex(v.bytes().let { if (it.size > 16) it.copyOf(16) else it }) + if (v.truncated || v.bytes().size > 16) "…" else ""
        else -> plain(v).let { if (it.length > DISPLAY_LIMIT) it.take(DISPLAY_LIMIT) + "…" else it }
            .map { if (it == '\n' || it == '\r' || it == '\t') ' ' else it }.joinToString("")
    }

    /** The exact value: what is edited and copied. */
    fun plain(v: DbValue): String = when (v) {
        DbValue.Null -> "NULL"
        is DbValue.Integer -> v.value.toString()
        is DbValue.Real -> v.value.toString()
        is DbValue.Text -> v.value
        is DbValue.Blob -> hex(v.bytes())
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun isJson(v: DbValue): Boolean {
        if (v !is DbValue.Text) return false
        val s = v.value.trimStart()
        if (!s.startsWith("{") && !s.startsWith("[")) return false
        // The end of a cut value is missing, so go by its first characters.
        return if (v.truncated) s.drop(1).trimStart().firstOrNull()?.let { it in "\"{[]}-0123456789tfn" } == true else Json.parseOrNull(s.trimEnd()) != null
    }

    /** `INTEGER`, `TEXT`, `BLOB`, `REAL` or `NUMERIC`, following SQLite's column affinity rules. */
    fun affinity(declaredType: String): String {
        val t = declaredType.uppercase()
        return when {
            "INT" in t -> "INTEGER"
            "CHAR" in t || "CLOB" in t || "TEXT" in t -> "TEXT"
            t.isEmpty() || "BLOB" in t -> "BLOB"
            "REAL" in t || "FLOA" in t || "DOUB" in t -> "REAL"
            else -> "NUMERIC"
        }
    }

    /**
     * Interprets typed text as a value for [column]. [previous] is the value being replaced; it decides for
     * columns that hold values of several types. Throws [IllegalArgumentException] with a message for the user.
     */
    fun parse(text: String, column: DbColumn, previous: DbValue? = null): DbValue {
        val trimmed = text.trim()
        fun number(): DbValue? = trimmed.toLongOrNull()?.let { DbValue.Integer(it) }
            ?: trimmed.takeIf { it.matches(NUMBER) }?.toDouble()?.let { DbValue.Real(it) }
        // SQLite lets any column hold text, so keep text as text wherever it already is.
        if (previous is DbValue.Text) return DbValue.Text(text)
        return when (affinity(column.type)) {
            "TEXT" -> DbValue.Text(text)
            "INTEGER" -> when (trimmed.lowercase()) {
                "true" -> DbValue.Integer(1)
                "false" -> DbValue.Integer(0)
                else -> trimmed.toLongOrNull()?.let { DbValue.Integer(it) } ?: bad(trimmed, "an integer", column)
            }
            "REAL" -> number()?.let { if (it is DbValue.Integer) DbValue.Real(it.value.toDouble()) else it } ?: bad(trimmed, "a number", column)
            "NUMERIC" -> number() ?: DbValue.Text(text)
            else -> when {
                // No declared type: go by what is there, or by what the text looks like.
                previous is DbValue.Integer || previous is DbValue.Real -> number() ?: DbValue.Text(text)
                previous is DbValue.Blob || column.type.isNotEmpty() -> blob(trimmed) ?: bad(trimmed, "hexadecimal bytes", column)
                else -> number() ?: DbValue.Text(text)
            }
        }
    }

    private val NUMBER = Regex("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?")

    private fun bad(text: String, expected: String, column: DbColumn): Nothing =
        throw IllegalArgumentException("\"${text.take(40)}\" is not $expected (${column.name} is ${column.type.ifEmpty { "untyped" }})")

    private fun blob(text: String): DbValue.Blob? {
        val digits = text.removePrefix("0x").filterNot { it.isWhitespace() }
        if (digits.length % 2 != 0 || digits.any { it.digitToIntOrNull(16) == null }) return null
        return DbValue.Blob(Base64Codec.encode(ByteArray(digits.length / 2) { digits.substring(it * 2, it * 2 + 2).toInt(16).toByte() }))
    }

    fun literal(v: DbValue): String = when (v) {
        DbValue.Null -> "NULL"
        is DbValue.Text -> "'" + v.value.replace("'", "''") + "'"
        is DbValue.Blob -> "X'" + hex(v.bytes()) + "'"
        is DbValue.Real -> when (v.value) {
            Double.POSITIVE_INFINITY -> "9e999"
            Double.NEGATIVE_INFINITY -> "-9e999"
            else -> v.value.toString()
        }
        is DbValue.Integer -> v.value.toString()
    }

    fun quoteName(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""

    /** A JSON object per row (an array for several). Cells that contain JSON are embedded as such. */
    fun toJson(columns: List<String>, rows: List<DbRow>): String {
        val names = HashMap<String, Int>()
        val keys = columns.map { c -> names.merge(c, 1, Int::plus)!!.let { if (it == 1) c else "$c ($it)" } }
        val objects = rows.map { row ->
            keys.indices.joinToString(",", "{", "}") { i ->
                val v = row.values[i]
                Json.stringify(keys[i]) + ":" + when (v) {
                    DbValue.Null -> "null"
                    is DbValue.Integer -> v.value.toString()
                    is DbValue.Real -> if (v.value.isFinite()) v.value.toString() else "null"
                    is DbValue.Text -> if (!v.truncated && isJson(v)) v.value.trim() else Json.stringify(v.value)
                    is DbValue.Blob -> Json.stringify(v.base64)
                }
            }
        }
        val json = if (objects.size == 1) objects[0] else objects.joinToString(",", "[", "]")
        return Json.reformatOrNull(json) ?: json
    }

    fun toCsv(columns: List<String>, rows: List<DbRow>): String {
        fun field(s: String) = if (s.any { it in "\",\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        return (listOf(columns.joinToString(",", transform = ::field)) + rows.map { row ->
            row.values.joinToString(",") { if (it == DbValue.Null) "" else field(plain(it)) }
        }).joinToString("\n")
    }

    fun toInserts(table: String, columns: List<String>, rows: List<DbRow>): String = rows.joinToString("\n") { row ->
        "INSERT INTO ${quoteName(table)} (${columns.joinToString { quoteName(it) }}) VALUES (${row.values.joinToString { literal(it) }});"
    }
}
