package np.com.manjultamrakar.peephole.database

import np.com.manjultamrakar.peephole.platform.toNSData

internal class CoreDataSource(
    override val name: String,
    override val path: String,
    private val editor: AppleStoreEditor?,
) : DatabaseSource, RowEditor {
    override val kind: String get() = "SwiftData / Core Data"

    override val readOnlyReason: String?
        get() = if (editor == null) "The app hasn't opened this store since Peephole started." else editor.readOnlyReason

    override val sqlReadOnlyReason: String
        get() = "SQL can't change a SwiftData or Core Data store. Edit or delete its rows in the table instead."

    override fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T = SystemSQLite.connect(path, readOnly = false) { db ->
        db.execute("PRAGMA query_only = 1")
        block(db)
    }

    override fun update(table: String, id: Long, column: String, value: Any?) {
        val row = rows(table, listOf(id)).firstOrNull() ?: error("The row no longer exists. Refresh and try again.")
        openEditor().update(row, column, if (value is ByteArray) value.toNSData() else value)?.let { error(it) }
    }

    override fun delete(table: String, ids: List<Long>): Int {
        val rows = rows(table, ids)
        openEditor().delete(rows)?.let { error(it) }
        return rows.size
    }

    private fun openEditor() = editor ?: error(readOnlyReason.orEmpty())

    private fun rows(table: String, ids: List<Long>): List<AppleStoreRow> = use(AccessMode.READ) { db ->
        val quoted = "\"" + table.replace("\"", "\"\"") + "\""
        var hasEntity = false
        db.query("SELECT 1 FROM pragma_table_info(?) WHERE name = 'Z_ENT'", listOf(table)) {
            hasEntity = true
            false
        }
        if (!hasEntity) error("Rows of $table can't be edited, because they aren't objects of the app")
        val found = ArrayList<AppleStoreRow>()
        for (id in ids) {
            db.query("SELECT e.Z_NAME FROM $quoted r JOIN Z_PRIMARYKEY e ON e.Z_ENT = r.Z_ENT WHERE r.Z_PK = ?", listOf(id)) { (entity) ->
                found += AppleStoreRow(entity as String, id)
                false
            }
        }
        found
    }
}
