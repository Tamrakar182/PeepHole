package np.com.manjultamrakar.peephole.protocol

/**
 * Encodes database requests (IDE → app) and results (app → IDE) as single-line JSON objects. They share
 * the socket with [EventCodec] lines and are told apart by their `t` field; peers that predate them
 * ignore the line.
 */
object DbCodec {
    const val REQUEST_TYPE = "db_request"
    const val RESULT_TYPE = "db_result"

    fun encodeRequest(id: Long, request: DbRequest): String {
        val m = linkedMapOf<String, Any?>("t" to REQUEST_TYPE, "id" to id)
        when (request) {
            DbRequest.ListDatabases -> m["op"] = "databases"
            is DbRequest.ListTables -> {
                m["op"] = "tables"
                m["db"] = request.database
            }
            is DbRequest.Rows -> {
                m["op"] = "rows"
                m["db"] = request.database
                m["table"] = request.table
                m["offset"] = request.offset
                m["limit"] = request.limit
                m["orderBy"] = request.orderBy
                m["desc"] = request.descending
                m["search"] = request.search
            }
            is DbRequest.Cell -> {
                m["op"] = "cell"
                m["db"] = request.database
                m["table"] = request.table
                m["key"] = values(request.key)
                m["column"] = request.column
            }
            is DbRequest.Update -> {
                m["op"] = "update"
                m["db"] = request.database
                m["table"] = request.table
                m["key"] = values(request.key)
                m["column"] = request.column
                m["value"] = value(request.value)
            }
            is DbRequest.Insert -> {
                m["op"] = "insert"
                m["db"] = request.database
                m["table"] = request.table
                m["values"] = request.values.mapValues { value(it.value) }
            }
            is DbRequest.Delete -> {
                m["op"] = "delete"
                m["db"] = request.database
                m["table"] = request.table
                m["keys"] = request.keys.map(::values)
            }
            is DbRequest.Execute -> {
                m["op"] = "execute"
                m["db"] = request.database
                m["sql"] = request.sql
                m["maxRows"] = request.maxRows
            }
        }
        return Json.stringify(m)
    }

    /** Returns the request id and the request (null when the operation is unknown), or null for other lines. */
    fun decodeRequest(line: String): Pair<Long, DbRequest?>? {
        val m = Json.parseOrNull(line) as? Map<*, *> ?: return null
        if (m["t"] != REQUEST_TYPE) return null
        val id = (m["id"] as? Number)?.toLong() ?: return null
        val request = try {
            request(m)
        } catch (_: RuntimeException) {
            null
        }
        return id to request
    }

    private fun request(m: Map<*, *>): DbRequest? {
        fun db() = m["db"] as String
        fun table() = m["table"] as String
        return when (m["op"]) {
            "databases" -> DbRequest.ListDatabases
            "tables" -> DbRequest.ListTables(db())
            "rows" -> DbRequest.Rows(
                db(), table(), m.long("offset"), m.long("limit").toInt(),
                m["orderBy"] as String?, m["desc"] == true, m["search"] as String?,
            )
            "cell" -> DbRequest.Cell(db(), table(), values(m["key"]), m["column"] as String)
            "update" -> DbRequest.Update(db(), table(), values(m["key"]), m["column"] as String, value(m["value"]))
            "insert" -> DbRequest.Insert(
                db(), table(),
                (m["values"] as Map<*, *>).entries.associate { (k, v) -> k as String to value(v) },
            )
            "delete" -> DbRequest.Delete(db(), table(), (m["keys"] as List<*>).map(::values))
            "execute" -> DbRequest.Execute(db(), m["sql"] as String, m.long("maxRows").toInt())
            else -> null
        }
    }

    fun encodeResult(id: Long, result: DbResult): String {
        val m = linkedMapOf<String, Any?>("t" to RESULT_TYPE, "id" to id)
        when (result) {
            is DbResult.Databases -> {
                m["kind"] = "databases"
                m["databases"] = result.databases.map {
                    mapOf(
                        "name" to it.name, "kind" to it.kind, "path" to it.path, "size" to it.size,
                        "readOnly" to it.readOnlyReason, "unavailable" to it.unavailableReason,
                    )
                }
            }
            is DbResult.Tables -> {
                m["kind"] = "tables"
                m["tables"] = result.tables.map { t ->
                    mapOf(
                        "name" to t.name, "view" to t.isView, "sql" to t.sql, "system" to t.isSystem,
                        "columns" to t.columns.map {
                            mapOf(
                                "name" to it.name, "type" to it.type, "notNull" to it.notNull,
                                "default" to it.defaultValue, "pk" to it.primaryKey, "generated" to it.generated,
                            )
                        },
                    )
                }
            }
            is DbResult.Rows -> {
                m["kind"] = "rows"
                m["rows"] = rows(result.rows)
                m["total"] = result.total
            }
            is DbResult.Cell -> {
                m["kind"] = "cell"
                m["value"] = value(result.value)
            }
            is DbResult.Changed -> {
                m["kind"] = "changed"
                m["count"] = result.count
            }
            is DbResult.Executed -> {
                m["kind"] = "executed"
                m["columns"] = result.columns
                m["rows"] = rows(result.rows)
                m["truncated"] = result.truncated
                m["statements"] = result.statements
                m["changes"] = result.changes
                m["durationMs"] = result.durationMs
                m["modified"] = result.modified
            }
            is DbResult.Error -> {
                m["kind"] = "error"
                m["message"] = result.message
            }
        }
        return Json.stringify(m)
    }

    /** Decodes a parsed `db_result` object. Malformed results become a [DbResult.Error]. */
    fun decodeResult(m: Map<*, *>): Pair<Long, DbResult>? {
        if (m["t"] != RESULT_TYPE) return null
        val id = (m["id"] as? Number)?.toLong() ?: return null
        val result = try {
            result(m)
        } catch (_: RuntimeException) {
            null
        }
        return id to (result ?: DbResult.Error("Unexpected reply from the app. Update the Peephole library or plugin."))
    }

    private fun result(m: Map<*, *>): DbResult? = when (m["kind"]) {
        "databases" -> DbResult.Databases(m.maps("databases").map {
            DbInfo(
                name = it["name"] as String,
                kind = it["kind"] as String,
                path = it["path"] as String?,
                size = it.long("size"),
                readOnlyReason = it["readOnly"] as String?,
                unavailableReason = it["unavailable"] as String?,
            )
        })
        "tables" -> DbResult.Tables(m.maps("tables").map { t ->
            DbTable(
                name = t["name"] as String,
                isView = t["view"] == true,
                columns = t.maps("columns").map {
                    DbColumn(
                        name = it["name"] as String,
                        type = it["type"] as String,
                        notNull = it["notNull"] == true,
                        defaultValue = it["default"] as String?,
                        primaryKey = it.long("pk").toInt(),
                        generated = it["generated"] == true,
                    )
                },
                sql = t["sql"] as String?,
                isSystem = t["system"] == true,
            )
        })
        "rows" -> DbResult.Rows(rows(m["rows"]), m.long("total"))
        "cell" -> DbResult.Cell(value(m["value"]))
        "changed" -> DbResult.Changed(m.long("count").toInt())
        "executed" -> DbResult.Executed(
            columns = (m["columns"] as List<*>?)?.map { it as String },
            rows = rows(m["rows"]),
            truncated = m["truncated"] == true,
            statements = m.long("statements").toInt(),
            changes = m.long("changes").toInt(),
            durationMs = m.long("durationMs"),
            modified = m["modified"] == true,
        )
        "error" -> DbResult.Error(m["message"] as String)
        else -> null
    }

    private fun rows(rows: List<DbRow>) = rows.map { listOf(values(it.key), values(it.values)) }

    private fun rows(raw: Any?): List<DbRow> = (raw as List<*>).map {
        val (key, values) = it as List<*>
        DbRow(values(key), values(values))
    }

    private fun values(list: List<DbValue>): List<Any?> = list.map(::value)
    private fun values(raw: Any?): List<DbValue> = (raw as List<*>).map(::value)

    // Text and integers are by far the most common, so they are written as plain JSON values.
    // Reals go through a string: JSON numbers would lose NaN/Infinity and the 1.0 vs 1 distinction.
    private fun value(v: DbValue): Any? = when (v) {
        DbValue.Null -> null
        is DbValue.Integer -> v.value
        is DbValue.Real -> mapOf("r" to v.value.toString())
        is DbValue.Text -> if (v.truncated) mapOf("s" to v.value) else v.value
        is DbValue.Blob -> if (v.truncated) mapOf("b" to v.base64, "cut" to true) else mapOf("b" to v.base64)
    }

    private fun value(raw: Any?): DbValue = when (raw) {
        null -> DbValue.Null
        is Long -> DbValue.Integer(raw)
        is String -> DbValue.Text(raw)
        is Map<*, *> -> when {
            "r" in raw -> DbValue.Real((raw["r"] as String).toDouble())
            "s" in raw -> DbValue.Text(raw["s"] as String, truncated = true)
            else -> DbValue.Blob(raw["b"] as String, truncated = raw["cut"] == true)
        }
        else -> throw IllegalArgumentException("bad value")
    }

    private fun Map<*, *>.long(key: String): Long = (this[key] as Number).toLong()
    private fun Map<*, *>.maps(key: String): List<Map<*, *>> = (this[key] as List<*>).map { it as Map<*, *> }
}
