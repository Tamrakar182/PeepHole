package np.com.manjultamrakar.peephole.database

import np.com.manjultamrakar.peephole.platform.Lock
import np.com.manjultamrakar.peephole.platform.canonicalPath
import np.com.manjultamrakar.peephole.platform.codePointLength
import np.com.manjultamrakar.peephole.platform.fileSize
import np.com.manjultamrakar.peephole.platform.isOutOfMemory
import np.com.manjultamrakar.peephole.platform.takeCodePoints
import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.SqlScript
import kotlin.time.TimeSource

internal class DatabaseInspector(private val discover: () -> List<DatabaseSource>) {
    private val lock = Lock()
    private val registered = HashMap<String, DatabaseSource>()

    fun register(source: DatabaseSource) = lock.withLock { registered[source.name] = source }

    fun unregister(name: String) {
        lock.withLock { registered.remove(name) }
    }

    fun handle(request: DbRequest): DbResult = try {
        when (request) {
            DbRequest.ListDatabases -> DbResult.Databases(sources().map(::describe))
            is DbRequest.ListTables -> source(request.database).use(AccessMode.READ) { DbResult.Tables(tables(it)) }
            is DbRequest.Rows -> source(request.database).use(AccessMode.READ) { rows(it, request) }
            is DbRequest.Cell -> source(request.database).use(AccessMode.READ) { cell(it, request) }
            is DbRequest.Update -> editor(request.database)?.let { update(it, request) } ?: write(request.database) { update(it, request) }
            is DbRequest.Insert -> editor(request.database)?.let { fail("Rows can't be added here. Add them in the app.") }
                ?: write(request.database) { insert(it, request) }
            is DbRequest.Delete -> editor(request.database)?.let { delete(it, request) } ?: write(request.database) { delete(it, request) }
            is DbRequest.Execute -> execute(request)
        }
    } catch (e: Exception) {
        DbResult.Error(e.message?.takeIf { it.isNotBlank() } ?: e.toString())
    } catch (e: Error) {
        if (!isOutOfMemory(e)) throw e
        DbResult.Error("Not enough memory in the app for this result")
    }

    private fun sources(): List<DatabaseSource> {
        val known = lock.withLock { registered.values.toList() }.sortedBy { it.name }
        val paths = known.mapNotNull { it.path }.map(::canonicalPath).toSet()
        val names = known.map { it.name }.toSet()
        return known + discover().filter { it.name !in names && it.path?.let(::canonicalPath) !in paths }.sortedBy { it.name }
    }

    private fun source(name: String): DatabaseSource =
        lock.withLock { registered[name] } ?: discover().firstOrNull { it.name == name } ?: fail("Database $name no longer exists")

    private fun describe(s: DatabaseSource) = DbInfo(
        name = s.name,
        kind = s.kind,
        path = s.path,
        size = s.path?.let { path -> fileSize(path).takeIf { it >= 0 }?.plus(fileSize("$path-wal").coerceAtLeast(0)) } ?: -1,
        readOnlyReason = s.readOnlyReason,
        unavailableReason = s.unavailableReason,
    )

    private fun editor(database: String): RowEditor? {
        val source = source(database)
        source.readOnlyReason?.let { fail(it) }
        return source as? RowEditor
    }

    private fun update(editor: RowEditor, r: DbRequest.Update): DbResult {
        editor.update(r.table, idOf(r.key), r.column, fromDb(r.value))
        return DbResult.Changed(1)
    }

    private fun delete(editor: RowEditor, r: DbRequest.Delete): DbResult = DbResult.Changed(editor.delete(r.table, r.keys.map(::idOf)))

    private fun idOf(key: List<DbValue>): Long = (key.singleOrNull() as? DbValue.Integer)?.value ?: fail(ROW_GONE)

    private fun write(database: String, block: (DatabaseSession) -> DbResult): DbResult {
        val source = source(database)
        source.readOnlyReason?.let { fail(it) }
        return source.use(AccessMode.WRITE, block)
    }

    private fun tables(db: DatabaseSession, only: String? = null): List<DbTable> {
        val found = ArrayList<Triple<String, Boolean, String?>>()
        db.query(
            "SELECT name, type, sql FROM sqlite_master WHERE type IN ('table', 'view') AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\'" +
                (if (only != null) " AND name = ?" else "") + " ORDER BY name COLLATE NOCASE",
            listOfNotNull(only),
        ) { (name, type, sql) -> found.add(Triple(name as String, type == "view", sql as String?)) }
        return found.map { (name, isView, sql) ->
            DbTable(name, isView, columns(db, name), sql, isSystem = name in SYSTEM_TABLES || SYSTEM_PREFIXES.any(name::startsWith))
        }
    }

    private fun columns(db: DatabaseSession, table: String): List<DbColumn> {
        val out = ArrayList<DbColumn>()
        fun read(pragma: String) = db.query("PRAGMA $pragma(${quote(table)})") { row ->
            val hidden = row.getOrNull(6) as Long? ?: 0L
            if (hidden != 1L) {
                out += DbColumn(
                    name = row[1] as String,
                    type = row[2] as String? ?: "",
                    notNull = row[3] == 1L,
                    defaultValue = row[4]?.toString(),
                    primaryKey = (row[5] as Long).toInt(),
                    generated = hidden >= 2,
                )
            }
            true
        }
        read("table_xinfo")
        if (out.isEmpty()) read("table_info")
        return out
    }

    private fun table(db: DatabaseSession, name: String) = tables(db, name).firstOrNull() ?: fail("Table $name no longer exists")

    private fun keyOf(table: DbTable): List<String> {
        if (table.isView) return emptyList()
        if (table.sql.orEmpty().substringAfterLast(')').contains(Regex("WITHOUT\\s+ROWID", RegexOption.IGNORE_CASE))) {
            return table.columns.filter { it.primaryKey > 0 }.sortedBy { it.primaryKey }.map { quote(it.name) }
        }
        return listOfNotNull(listOf("rowid", "_rowid_", "oid").firstOrNull { alias -> table.columns.none { it.name.equals(alias, true) } })
    }

    private fun column(table: DbTable, name: String) =
        table.columns.firstOrNull { it.name == name } ?: fail("Column $name no longer exists in ${table.name}")

    private fun rows(db: DatabaseSession, r: DbRequest.Rows): DbResult {
        val table = table(db, r.table)
        val key = keyOf(table)
        val from = StringBuilder(" FROM ").append(quote(table.name))
        val args = ArrayList<Any?>()
        val search = r.search
        if (!search.isNullOrEmpty() && table.columns.isNotEmpty()) {
            val pattern = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            from.append(table.columns.joinToString(" OR ", " WHERE ") { "CAST(${quote(it.name)} AS TEXT) LIKE ? ESCAPE '\\'" })
            table.columns.forEach { _ -> args += pattern }
        }
        var total = 0L
        db.query("SELECT COUNT(*)$from", args) {
            total = it[0] as Long
            true
        }
        val order = r.orderBy?.let { listOf(quote(column(table, it).name) + if (r.descending) " DESC" else " ASC") + key }.orEmpty()
        val select = key + table.columns.map {
            val c = quote(it.name)
            "CASE WHEN typeof($c) IN ('text', 'blob') THEN substr($c, 1, ${CELL_LIMIT + 1}) ELSE $c END"
        }
        val sql = "SELECT " + select.joinToString() + from +
            (if (order.isEmpty()) "" else order.joinToString(prefix = " ORDER BY ")) + " LIMIT ? OFFSET ?"
        val out = ArrayList<DbRow>()
        db.query(sql, args + r.limit.toLong() + r.offset) { row ->
            out += DbRow(row.take(key.size).map { toDb(it) }, row.drop(key.size).map { toDb(it, CELL_LIMIT) })
            true
        }
        return DbResult.Rows(out, total)
    }

    private fun cell(db: DatabaseSession, r: DbRequest.Cell): DbResult {
        val table = table(db, r.table)
        val c = quote(column(table, r.column).name)
        val (where, args) = match(table, r.key)
        var head: Any? = null
        var found = false
        fun chunk(offset: Int, onValue: (Any?) -> Unit) = db.query(
            "SELECT CASE WHEN typeof($c) IN ('text', 'blob') THEN substr($c, ${offset + 1}, $CHUNK) ELSE $c END FROM ${quote(table.name)} WHERE $where",
            args,
        ) {
            onValue(it[0])
            false
        }
        chunk(0) {
            head = it
            found = true
        }
        if (!found) fail(ROW_GONE)
        when (val first = head) {
            is String -> {
                val text = StringBuilder(first)
                var size = first.codePointLength()
                var last = size
                while (last == CHUNK && size < CELL_MAX) chunk(size) {
                    val part = it as? String ?: ""
                    text.append(part)
                    last = part.codePointLength()
                    size += last
                }
                return DbResult.Cell(DbValue.Text(text.toString(), truncated = last == CHUNK))
            }
            is ByteArray -> {
                val chunks = arrayListOf(first)
                var size = first.size
                var last = first.size
                while (last == CHUNK && size < CELL_MAX) chunk(size) {
                    val part = it as? ByteArray ?: ByteArray(0)
                    chunks += part
                    last = part.size
                    size += last
                }
                val bytes = ByteArray(size)
                var offset = 0
                for (part in chunks) {
                    part.copyInto(bytes, offset)
                    offset += part.size
                }
                return DbResult.Cell(DbValue.Blob(Base64Codec.encode(bytes), truncated = last == CHUNK))
            }
            else -> return DbResult.Cell(toDb(first))
        }
    }

    private fun update(db: DatabaseSession, r: DbRequest.Update): DbResult {
        val table = table(db, r.table)
        val (where, args) = match(table, r.key)
        val n = db.execute(
            "UPDATE ${quote(table.name)} SET ${quote(column(table, r.column).name)} = ? WHERE $where",
            listOf(fromDb(r.value)) + args,
        )
        if (n != 1) fail(ROW_GONE)
        return DbResult.Changed(n)
    }

    private fun insert(db: DatabaseSession, r: DbRequest.Insert): DbResult {
        val table = table(db, r.table)
        val names = r.values.keys.map { quote(column(table, it).name) }
        val sql = "INSERT INTO ${quote(table.name)} " + if (names.isEmpty()) {
            "DEFAULT VALUES"
        } else {
            "(${names.joinToString()}) VALUES (${names.joinToString { "?" }})"
        }
        return DbResult.Changed(db.execute(sql, r.values.values.map(::fromDb)))
    }

    private fun delete(db: DatabaseSession, r: DbRequest.Delete): DbResult {
        val table = table(db, r.table)
        return DbResult.Changed(r.keys.sumOf { key ->
            val (where, args) = match(table, key)
            db.execute("DELETE FROM ${quote(table.name)} WHERE $where", args)
        })
    }

    private fun match(table: DbTable, key: List<DbValue>): Pair<String, List<Any?>> {
        val columns = keyOf(table)
        if (columns.isEmpty()) fail("Rows of ${table.name} can't be edited")
        if (columns.size != key.size) fail("The structure of ${table.name} changed. Refresh and try again.")
        return columns.joinToString(" AND ") { "$it IS ?" } to key.map(::fromDb)
    }

    private class Progress {
        var columns: List<String>? = null
        val rows = ArrayList<DbRow>()
        var truncated = false
        var changes = 0
    }

    private fun execute(r: DbRequest.Execute): DbResult {
        val statements = SqlScript.split(r.sql)
        if (statements.isEmpty()) fail("Nothing to run")
        if (statements.any { it.isTransactionControl }) {
            fail("BEGIN, COMMIT, ROLLBACK and SAVEPOINT aren't supported. The statements of a script already run in one transaction.")
        }
        val source = source(r.database)
        val readOnly = statements.all { it.isReadOnly }
        val mode = when {
            readOnly -> AccessMode.READ
            statements.all { it.canRunInTransaction } -> AccessMode.WRITE
            else -> AccessMode.NO_TRANSACTION
        }
        if (statements.any { !it.isReadOnly && it.verb != "PRAGMA" }) {
            (source.readOnlyReason ?: (source as? RowEditor)?.sqlReadOnlyReason)?.let { fail(it) }
        }
        val start = TimeSource.Monotonic.markNow()
        val progress = source.use(mode) { db ->
            Progress().also { p ->
                for (s in statements) {
                    if (!s.returnsRows) {
                        val n = db.execute(s.text)
                        if (s.changesRows) p.changes += n
                        continue
                    }
                    p.rows.clear()
                    p.truncated = false
                    var budget = RESULT_LIMIT
                    var returned = 0
                    p.columns = db.query(s.text) { row ->
                        returned++
                        if (p.rows.size >= r.maxRows || budget <= 0) {
                            p.truncated = true
                            return@query s.changesRows
                        }
                        val values = row.map { toDb(it, SQL_CELL_LIMIT) }
                        budget -= values.sumOf { v -> (v as? DbValue.Text)?.value?.length ?: (v as? DbValue.Blob)?.base64?.length ?: 8 }
                        p.rows += DbRow(emptyList(), values)
                        true
                    }
                    if (s.changesRows) p.changes += returned
                }
            }
        }
        return DbResult.Executed(
            columns = progress.columns,
            rows = progress.rows,
            truncated = progress.truncated,
            statements = statements.size,
            changes = progress.changes,
            durationMs = start.elapsedNow().inWholeMilliseconds,
            modified = !readOnly,
        )
    }

    private fun toDb(v: Any?, limit: Int = Int.MAX_VALUE): DbValue = when (v) {
        null -> DbValue.Null
        is Long -> DbValue.Integer(v)
        is Double -> DbValue.Real(v)
        is ByteArray -> if (v.size > limit) DbValue.Blob(Base64Codec.encode(v.copyOf(limit)), true) else DbValue.Blob(Base64Codec.encode(v))
        else -> {
            val s = v.toString()
            if (s.codePointLength() <= limit) DbValue.Text(s) else DbValue.Text(s.takeCodePoints(limit), true)
        }
    }

    private fun fromDb(v: DbValue): Any? = when (v) {
        DbValue.Null -> null
        is DbValue.Integer -> v.value
        is DbValue.Real -> v.value
        is DbValue.Text -> if (v.truncated) fail("Value is incomplete") else v.value
        is DbValue.Blob -> if (v.truncated) fail("Value is incomplete") else v.bytes()
    }

    private fun quote(name: String) = "\"" + name.replace("\"", "\"\"") + "\""

    private fun fail(message: String): Nothing = throw IllegalStateException(message)

    private companion object {
        const val CELL_LIMIT = 8 * 1024
        const val SQL_CELL_LIMIT = 512 * 1024
        const val RESULT_LIMIT = 8 * 1024 * 1024
        const val CHUNK = 256 * 1024
        const val CELL_MAX = 16 * 1024 * 1024
        const val ROW_GONE = "The row no longer exists. Refresh and try again."
        val SYSTEM_TABLES = setOf(
            "android_metadata", "room_master_table",
            "Z_METADATA", "Z_MODELCACHE", "Z_PRIMARYKEY", "ACHANGE", "ATRANSACTION", "ATRANSACTIONSTRING",
        )
        val SYSTEM_PREFIXES = listOf("ANSCK")
    }
}
