package np.com.manjultamrakar.peephole.protocol

/** Listed in [InspectorEvent.Hello.features] by apps that answer [DbRequest]s. */
const val FEATURE_DATABASE = "database"

/** A single SQLite value. */
sealed class DbValue {
    object Null : DbValue() {
        override fun toString() = "Null"
    }
    data class Integer(val value: Long) : DbValue()
    data class Real(val value: Double) : DbValue()

    /** [truncated] values are only a prefix; load the rest with [DbRequest.Cell]. */
    data class Text(val value: String, val truncated: Boolean = false) : DbValue()
    data class Blob(val base64: String, val truncated: Boolean = false) : DbValue() {
        fun bytes(): ByteArray = Base64Codec.decode(base64)
    }

    val isTruncated: Boolean get() = (this is Text && truncated) || (this is Blob && truncated)
}

data class DbInfo(
    /** Also the id used in requests. */
    val name: String,
    /** How it is accessed, e.g. `Room` or `SQLite file`. */
    val kind: String,
    val path: String? = null,
    /** File size in bytes, or -1 when unknown (e.g. in-memory). */
    val size: Long = -1,
    /** Why the database can't be edited, or null when it can. */
    val readOnlyReason: String? = null,
    /** Why the database can't be opened at all (e.g. encrypted), or null when it can. */
    val unavailableReason: String? = null,
)

data class DbColumn(
    val name: String,
    /** Declared type, e.g. `INTEGER`; may be empty. */
    val type: String,
    val notNull: Boolean = false,
    /** Default value as an SQL expression. */
    val defaultValue: String? = null,
    /** 1-based position within the primary key, or 0. */
    val primaryKey: Int = 0,
    val generated: Boolean = false,
)

data class DbTable(
    val name: String,
    val isView: Boolean,
    val columns: List<DbColumn>,
    val sql: String?,
    /** Bookkeeping tables such as `room_master_table`. */
    val isSystem: Boolean = false,
)

data class DbRow(
    /** Identifies the row in later requests. Empty for views and query results, which can't be edited. */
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
        /** Keeps rows with any column containing this text. */
        val search: String? = null,
    ) : DbRequest()

    /** Loads one value in full. */
    data class Cell(val database: String, val table: String, val key: List<DbValue>, val column: String) : DbRequest()
    data class Update(
        val database: String,
        val table: String,
        val key: List<DbValue>,
        val column: String,
        val value: DbValue,
    ) : DbRequest()

    /** Columns left out of [values] get their default. */
    data class Insert(val database: String, val table: String, val values: Map<String, DbValue>) : DbRequest()
    data class Delete(val database: String, val table: String, val keys: List<List<DbValue>>) : DbRequest()

    /** Runs one or more `;`-separated statements. */
    data class Execute(val database: String, val sql: String, val maxRows: Int) : DbRequest()
}

sealed class DbResult {
    data class Databases(val databases: List<DbInfo>) : DbResult()
    data class Tables(val tables: List<DbTable>) : DbResult()
    data class Rows(val rows: List<DbRow>, val total: Long) : DbResult()
    data class Cell(val value: DbValue) : DbResult()
    data class Changed(val count: Int) : DbResult()

    /** Outcome of [DbRequest.Execute]; [columns]/[rows] hold the last result set, if any statement had one. */
    data class Executed(
        val columns: List<String>?,
        val rows: List<DbRow>,
        /** More rows were available than requested. */
        val truncated: Boolean,
        val statements: Int,
        /** Rows inserted, updated or deleted. */
        val changes: Int,
        val durationMs: Long,
        /** True when a statement may have modified data or the schema. */
        val modified: Boolean,
    ) : DbResult()

    data class Error(val message: String) : DbResult()
}
