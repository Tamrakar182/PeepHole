package np.com.manjultamrakar.peephole.bridge

import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.format.DbText
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue

internal class Databases(private val client: InspectorClient) {
    private class Grid(val database: String, val table: DbTable?, val columns: List<DbColumn>, val rows: List<DbRow>)
    private class Opened(val grid: Grid, val row: DbRow, val column: DbColumn, val value: DbValue)

    private var infos = emptyMap<String, DbInfo>()
    private val tables = HashMap<Pair<String, String>, DbTable>()
    private val grids = LinkedHashMap<Int, Grid>()
    private var lastGrid = 0

    fun forget() {
        infos = emptyMap()
        tables.clear()
        grids.clear()
    }

    fun handle(method: Any?, params: Params, reply: Reply): Boolean {
        when (method) {
            "databases" -> listDatabases(reply)
            "tables" -> listTables(params.text("database"), reply)
            "rows" -> readRows(params, reply)
            "cell" -> openCell(params, reply)
            "update" -> update(params, reply)
            "deleteRow" -> opened(params).let {
                change(DbRequest.Delete(it.grid.database, editableTable(it), listOf(it.row.key)), reply)
            }
            "sql" -> runSql(params, reply)
            else -> return false
        }
        return true
    }

    private fun listDatabases(reply: Reply) = ask<DbResult.Databases>(DbRequest.ListDatabases, reply) { result ->
        infos = result.databases.associateBy { it.name }
        reply.result(result.databases.map {
            mapOf(
                "name" to it.name,
                "kind" to it.kind,
                "size" to if (it.size >= 0) EntryText.size(it.size) else null,
                "readOnly" to it.readOnlyReason,
                "unavailable" to it.unavailableReason,
            )
        })
    }

    private fun listTables(database: String, reply: Reply) = ask<DbResult.Tables>(DbRequest.ListTables(database), reply) { result ->
        tables.keys.removeAll { it.first == database }
        result.tables.forEach { tables[database to it.name] = it }
        reply.result(result.tables.sortedBy { it.isSystem }.map { mapOf("name" to it.name, "view" to it.isView, "system" to it.isSystem) })
    }

    private fun readRows(params: Params, reply: Reply) {
        val database = params.text("database")
        val table = tables[database to params.text("table")] ?: throw IllegalArgumentException("Reload the databases first")
        val request = DbRequest.Rows(
            database, table.name, params.number("offset").toLong(), PAGE_SIZE,
            params.textOrNull("orderBy"), params.flag("descending"), params.textOrNull("search")?.ifEmpty { null },
        )
        ask<DbResult.Rows>(request, reply) { result ->
            if (result.rows.any { it.values.size != table.columns.size }) {
                return@ask reply.error("The structure of ${table.name} changed. Reload the databases.")
            }
            reply.result(
                render(Grid(database, table, table.columns, result.rows)) +
                    mapOf("total" to result.total, "pageSize" to PAGE_SIZE, "readOnly" to readOnlyReason(database, table)),
            )
        }
    }

    private fun readOnlyReason(database: String, table: DbTable): String? =
        infos[database]?.readOnlyReason ?: if (table.isView) "Views can't be edited" else null

    private fun runSql(params: Params, reply: Reply) {
        val database = params.text("database")
        ask<DbResult.Executed>(DbRequest.Execute(database, params.text("sql"), MAX_ROWS), reply) { result ->
            val summary = listOfNotNull(
                result.columns?.let { count(result.rows.size) + if (result.truncated) " (more available, add a LIMIT / OFFSET)" else "" },
                if (result.changes > 0 || result.modified && result.columns == null) count(result.changes) + " changed" else null,
                if (result.statements > 1) "${result.statements} statements" else null,
                EntryText.duration(result.durationMs),
            ).joinToString(" · ")
            val grid = result.columns?.let { names -> render(Grid(database, null, names.map { DbColumn(it, "") }, result.rows)) }
            reply.result(mapOf("summary" to summary, "modified" to result.modified, "grid" to grid))
        }
    }

    private fun count(rows: Int) = if (rows == 1) "1 row" else "$rows rows"

    private fun render(grid: Grid): Map<String, Any?> {
        val id = ++lastGrid
        grids[id] = grid
        if (grids.size > KEPT_GRIDS) grids.remove(grids.keys.first())
        return mapOf(
            "grid" to id,
            "columns" to grid.columns.map { mapOf("name" to it.name, "type" to it.type, "primaryKey" to (it.primaryKey > 0)) },
            "rows" to grid.rows.map { row -> row.values.map { if (it == DbValue.Null) null else DbText.display(it) } },
        )
    }

    private fun opened(params: Params): Opened {
        val grid = grids[params.number("grid")] ?: throw IllegalArgumentException("These rows are outdated. Refresh them.")
        val row = grid.rows[params.number("row")]
        val column = params.number("column")
        return Opened(grid, row, grid.columns[column], row.values[column])
    }

    private fun openCell(params: Params, reply: Reply) {
        val cell = opened(params)
        val table = cell.grid.table
        if (!cell.value.isTruncated || table == null || cell.row.key.isEmpty()) return reply.result(describe(cell, cell.value))
        ask<DbResult.Cell>(DbRequest.Cell(cell.grid.database, table.name, cell.row.key, cell.column.name), reply) {
            reply.result(describe(cell, it.value))
        }
    }

    private fun describe(cell: Opened, value: DbValue): Map<String, Any?> {
        val table = cell.grid.table
        val keyed = table != null && readOnlyReason(cell.grid.database, table) == null && cell.row.key.isNotEmpty()
        return mapOf(
            "column" to cell.column.name,
            "type" to cell.column.type.lowercase(),
            "isNull" to (value == DbValue.Null),
            "text" to if (value == DbValue.Null) "" else DbText.plain(value),
            "json" to if (DbText.isJson(value)) Render.text(DbText.plain(value), extension = "json", verbatim = true) else null,
            "truncated" to value.isTruncated,
            "editable" to (keyed && !cell.column.generated && !value.isTruncated),
            "nullable" to !cell.column.notNull,
            "deletable" to keyed,
        )
    }

    private fun editableTable(cell: Opened): String {
        val table = cell.grid.table?.takeIf { cell.row.key.isNotEmpty() } ?: throw IllegalArgumentException("This row can't be edited")
        readOnlyReason(cell.grid.database, table)?.let { throw IllegalArgumentException(it) }
        return table.name
    }

    private fun update(params: Params, reply: Reply) {
        val cell = opened(params)
        val table = editableTable(cell)
        val value = params.textOrNull("text")?.let { DbText.parse(it, cell.column, cell.value.takeIf { old -> old != DbValue.Null }) } ?: DbValue.Null
        change(DbRequest.Update(cell.grid.database, table, cell.row.key, cell.column.name, value), reply)
    }

    private fun change(request: DbRequest, reply: Reply) = ask<DbResult.Changed>(request, reply) { reply.result(it.count) }

    private inline fun <reified T : DbResult> ask(request: DbRequest, reply: Reply, crossinline onResult: (T) -> Unit) {
        client.request(request) { result ->
            when (result) {
                is T -> onResult(result)
                is DbResult.Error -> reply.error(result.message)
                else -> reply.error("Unexpected reply from the app")
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_ROWS = 1000
        const val KEPT_GRIDS = 8
    }
}
