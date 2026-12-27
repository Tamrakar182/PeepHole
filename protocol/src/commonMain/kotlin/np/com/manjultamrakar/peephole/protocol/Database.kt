package np.com.manjultamrakar.peephole.protocol

const val FEATURE_DATABASE = "database"

sealed class DbValue {
    object Null : DbValue() {
        override fun toString() = "Null"
    }
    data class Integer(val value: Long) : DbValue()
    data class Real(val value: Double) : DbValue()

    data class Text(val value: String, val truncated: Boolean = false) : DbValue()
    data class Blob(val base64: String, val truncated: Boolean = false) : DbValue() {
        fun bytes(): ByteArray = Base64Codec.decode(base64)
    }

    val isTruncated: Boolean get() = (this is Text && truncated) || (this is Blob && truncated)
}

data class DbInfo(
    val name: String,
    val kind: String,
    val path: String? = null,
    val size: Long = -1,
    val readOnlyReason: String? = null,
    val unavailableReason: String? = null,
)

data class DbColumn(
    val name: String,
    val type: String,
    val notNull: Boolean = false,
    val defaultValue: String? = null,
    val primaryKey: Int = 0,
    val generated: Boolean = false,
)

data class DbTable(
    val name: String,
    val isView: Boolean,
    val columns: List<DbColumn>,
    val sql: String?,
    val isSystem: Boolean = false,
)

data class DbRow(
    val key: List<DbValue>,
    val values: List<DbValue>,
)

sealed class DbRequest {
    object ListDatabases : DbRequest()
    data class ListTables(val database: String) : DbRequest()
    data class Rows(
        val database: String,
        val table: String,
        val offset: Long,
        val limit: Int,
        val orderBy: String? = null,
        val descending: Boolean = false,
        val search: String? = null,
    ) : DbRequest()

    data class Cell(val database: String, val table: String, val key: List<DbValue>, val column: String) : DbRequest()
    data class Update(
        val database: String,
        val table: String,
        val key: List<DbValue>,
        val column: String,
        val value: DbValue,
    ) : DbRequest()

    data class Insert(val database: String, val table: String, val values: Map<String, DbValue>) : DbRequest()
    data class Delete(val database: String, val table: String, val keys: List<List<DbValue>>) : DbRequest()

    data class Execute(val database: String, val sql: String, val maxRows: Int) : DbRequest()
}

sealed class DbResult {
    data class Databases(val databases: List<DbInfo>) : DbResult()
    data class Tables(val tables: List<DbTable>) : DbResult()
    data class Rows(val rows: List<DbRow>, val total: Long) : DbResult()
    data class Cell(val value: DbValue) : DbResult()
    data class Changed(val count: Int) : DbResult()

    data class Executed(
        val columns: List<String>?,
        val rows: List<DbRow>,
        val truncated: Boolean,
        val statements: Int,
        val changes: Int,
        val durationMs: Long,
        val modified: Boolean,
    ) : DbResult()

    data class Error(val message: String) : DbResult()
}
