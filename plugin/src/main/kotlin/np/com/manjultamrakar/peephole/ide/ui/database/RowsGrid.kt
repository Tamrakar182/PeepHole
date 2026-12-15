package np.com.manjultamrakar.peephole.ide.ui.database

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.ui.ColoredTableCellRenderer
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.ide.ui.BodyViewer
import np.com.manjultamrakar.peephole.ide.ui.Format
import np.com.manjultamrakar.peephole.ide.ui.PeepholeNotifications
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.Json
import java.awt.BorderLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultCellEditor
import javax.swing.Icon
import javax.swing.JPanel
import javax.swing.JTable
import javax.swing.ListSelectionModel
import javax.swing.table.AbstractTableModel

/** Rows of a table or query on the left, the selected value (JSON formatted) on the right. */
internal class RowsGrid(
    private val project: Project,
    /** Provides editing and full values; null for query results. */
    private val source: Source?,
) : JPanel(BorderLayout()) {

    interface Source {
        val tableName: String?
        /** Why cells can't be edited, or null when they can. */
        val readOnlyReason: String?
        fun loadFull(row: DbRow, column: DbColumn, onValue: (DbValue) -> Unit)
        fun save(row: DbRow, column: DbColumn, value: DbValue)
        fun headerClicked(column: DbColumn)
        fun extraRowActions(): List<AnAction>
    }

    var columns: List<DbColumn> = emptyList()
        private set
    var rows: List<DbRow> = emptyList()
        private set
    private var json: List<BooleanArray> = emptyList()
    private var sortColumn: String? = null
    private var sortDescending = false

    private val model = object : AbstractTableModel() {
        override fun getRowCount() = rows.size
        override fun getColumnCount() = columns.size
        override fun getColumnName(column: Int) =
            columns[column].name + if (columns[column].name == sortColumn) (if (sortDescending) "  ▼" else "  ▲") else ""
        override fun getValueAt(rowIndex: Int, columnIndex: Int): Any = rows[rowIndex].values[columnIndex].let { if (it == DbValue.Null) "" else DbText.plain(it) }
        override fun isCellEditable(rowIndex: Int, columnIndex: Int) = canEdit(columnIndex) && isSimple(rowIndex, columnIndex)
        override fun setValueAt(value: Any?, rowIndex: Int, columnIndex: Int) {
            if (value == getValueAt(rowIndex, columnIndex)) return
            val column = columns[columnIndex]
            val row = rows[rowIndex]
            val parsed = try {
                DbText.parse(value.toString(), column, row.values[columnIndex])
            } catch (e: IllegalArgumentException) {
                PeepholeNotifications.error(project, e.message ?: "Invalid value")
                return
            }
            source?.save(row, column, parsed)
        }
    }

    val table: JBTable = object : JBTable(model) {
        override fun getToolTipText(event: MouseEvent): String? = null
    }.apply {
        autoResizeMode = JTable.AUTO_RESIZE_OFF
        cellSelectionEnabled = true
        selectionModel.selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        tableHeader.reorderingAllowed = false
        putClientProperty("JTable.autoStartsEdit", false)
        putClientProperty("terminateEditOnFocusLost", true)
        setDefaultRenderer(Any::class.java, CellRenderer())
        setDefaultEditor(Any::class.java, DefaultCellEditor(JBTextField()).apply { clickCountToStart = 2 })
    }

    private val viewer = BodyViewer(
        project,
        listOfNotNull(
            action("Copy JSON (Compact)", AllIcons.Json.Object, { selectedIsJson() }) { copyValue { Json.reformatOrNull(DbText.plain(it), pretty = false) } },
            if (source != null) action("Edit Value…", AllIcons.Actions.Edit, { canEditSelected() }) { editSelected() } else null,
        ),
        contentName = "Value",
    )
    private var shown: Pair<List<DbValue>, String>? = null
    private var shownValue: DbValue? = null

    init {
        add(OnePixelSplitter(false, 0.65f).apply {
            firstComponent = ScrollPaneFactory.createScrollPane(table, true)
            secondComponent = viewer
        }, BorderLayout.CENTER)

        table.selectionModel.addListSelectionListener { if (!it.valueIsAdjusting) showSelected() }
        table.columnModel.selectionModel.addListSelectionListener { if (!it.valueIsAdjusting) showSelected() }
        table.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                val row = table.rowAtPoint(e.point)
                val column = table.columnAtPoint(e.point)
                // Short values are edited in place by the table's own editor.
                if (e.clickCount == 2 && e.button == MouseEvent.BUTTON1 && row >= 0 && column >= 0 && canEdit(column) && !isSimple(row, column)) editSelected()
            }
        })
        table.tableHeader.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1) return
                columns.getOrNull(table.columnAtPoint(e.point))?.let { source?.headerClicked(it) }
            }
        })
        PopupHandler.installPopupMenu(table, createMenu(), "PeepholeRowsPopup")
        action("Copy", null, { true }) { copySelection() }.registerCustomShortcutSet(CommonShortcuts.getCopy(), table)
        showSelected()
    }

    val isEditing: Boolean get() = table.isEditing
    val selectedRows: List<DbRow> get() = table.selectedRows.toList().mapNotNull { rows.getOrNull(it) }

    fun setEmptyText(text: String) {
        table.emptyText.text = text
    }

    /** Replaces the content. Keeps the selection and column widths when the columns are the same. */
    fun show(newColumns: List<DbColumn>, newRows: List<DbRow>, sortedBy: String? = null, descending: Boolean = false) {
        val sameColumns = newColumns == columns
        val sameOrder = sortedBy == sortColumn && descending == sortDescending
        if (sameColumns && sameOrder && newRows == rows) return
        if (table.isEditing) table.cellEditor.cancelCellEditing()
        val selectedKeys = if (sameColumns) selectedRows.map { it.key }.filter { it.isNotEmpty() }.toSet() else emptySet()
        val selectedColumn = table.selectedColumn
        // Widths follow the content, so they are only worth keeping once there was some.
        val hadRows = rows.isNotEmpty()
        val widths = if (sameColumns && hadRows) (0 until table.columnCount).map { table.columnModel.getColumn(it).preferredWidth } else null

        columns = newColumns
        rows = newRows
        sortColumn = sortedBy
        sortDescending = descending
        json = newRows.map { row -> BooleanArray(row.values.size) { DbText.isJson(row.values[it]) } }
        if (sameColumns && sameOrder && hadRows) {
            model.fireTableDataChanged()
        } else {
            model.fireTableStructureChanged()
            columns.indices.forEach { table.columnModel.getColumn(it).preferredWidth = widths?.get(it) ?: preferredWidth(it) }
        }
        if (selectedKeys.isNotEmpty() && selectedColumn in columns.indices) {
            rows.forEachIndexed { i, r -> if (r.key in selectedKeys) table.addRowSelectionInterval(i, i) }
            if (table.selectedRow >= 0) table.setColumnSelectionInterval(selectedColumn, selectedColumn)
        }
        showSelected()
    }

    private fun preferredWidth(column: Int): Int {
        val metrics = table.getFontMetrics(table.font)
        val header = metrics.stringWidth(columns[column].name) + JBUI.scale(48)
        val content = rows.take(50).maxOfOrNull { metrics.stringWidth(DbText.display(it.values[column]).take(80)) } ?: 0
        return maxOf(header, content + JBUI.scale(if (rows.take(50).indices.any { json[it][column] }) 38 else 18)).coerceAtMost(JBUI.scale(320))
    }

    // ---- selected value ----

    private fun selected(): Triple<DbRow, DbColumn, DbValue>? {
        val row = rows.getOrNull(table.selectedRow) ?: return null
        val index = table.selectedColumn
        val column = columns.getOrNull(index) ?: return null
        return Triple(row, column, row.values[index])
    }

    private fun showSelected() {
        val (row, column, value) = selected() ?: run {
            shown = null
            shownValue = null
            viewer.show("", "Select a cell to see its value", null)
            return
        }
        // Compare the content too: the row may have been reloaded with another value.
        val id = row.key + value to column.name
        if (id == shown && shownValue != null) return
        shown = id
        view(column, value)
        if (value.isTruncated) withFull(row, column, value) { if (shown == id && !it.isTruncated) view(column, it) }
    }

    private fun view(column: DbColumn, value: DbValue) {
        shownValue = value
        val isJson = DbText.isJson(value)
        val type = when (value) {
            DbValue.Null -> "NULL"
            is DbValue.Integer -> "INTEGER"
            is DbValue.Real -> "REAL"
            is DbValue.Text -> (if (isJson) "JSON" else "TEXT") + " · ${value.value.length} characters"
            is DbValue.Blob -> "BLOB · ${Format.size(value.bytes().size.toLong())}"
        }
        val meta = "${column.name} · $type" + if (value.isTruncated) " · cut" else ""
        when {
            value is DbValue.Blob -> viewer.show(viewer.hexDump(value.bytes()), meta, null, "txt")
            isJson && !value.isTruncated -> viewer.show(DbText.plain(value), meta, null, "json", verbatim = true)
            else -> viewer.show(DbText.plain(value), meta, null, "txt")
        }
    }

    private fun withFull(row: DbRow, column: DbColumn, value: DbValue, block: (DbValue) -> Unit) {
        if (value.isTruncated && source != null && row.key.isNotEmpty()) source.loadFull(row, column, block) else block(value)
    }

    // ---- editing ----

    private fun canEdit(column: Int) = source != null && source.readOnlyReason == null && columns.getOrNull(column)?.generated == false

    private fun canEditSelected() = selected()?.let { it.first.key.isNotEmpty() && canEdit(table.selectedColumn) } == true

    /** Fits a one-line text field. */
    private fun isSimple(row: Int, column: Int): Boolean = when (val v = rows[row].values[column]) {
        is DbValue.Blob -> false
        is DbValue.Text -> !json[row][column] && !v.truncated && v.value.length <= 200 && v.value.none { it == '\n' || it == '\r' }
        else -> true
    }

    private fun editSelected() {
        val (row, column, value) = selected() ?: return
        withFull(row, column, value) { full ->
            if (full.isTruncated) {
                PeepholeNotifications.error(project, "The value is too large to edit")
                return@withFull
            }
            val dialog = EditValueDialog(project, column, full)
            if (dialog.showAndGet() && dialog.value != full) source?.save(row, column, dialog.value)
        }
    }

    // ---- copying ----

    private fun selectedIsJson() = selected()?.let { DbText.isJson(it.third) } == true

    private fun copyValue(render: (DbValue) -> String?) {
        val (row, column, value) = selected() ?: return
        withFull(row, column, value) { full ->
            copy(render(full) ?: DbText.plain(full))
            if (full.isTruncated) PeepholeNotifications.error(project, "The value is too large; only its beginning was copied")
        }
    }

    /** One cell: its exact value. Several: tab-separated. */
    private fun copySelection() {
        val rowIndices = table.selectedRows
        val columnIndices = table.selectedColumns
        if (rowIndices.size == 1 && columnIndices.size == 1) return copyValue(DbText::plain)
        if (rowIndices.isEmpty()) return
        withFullRows { full ->
            copy(full.joinToString("\n") { r -> columnIndices.joinToString("\t") { DbText.plain(r.values[it]) } })
        }
    }

    /** Loads the cut values of the selected rows, then calls [block] once. */
    private fun withFullRows(block: (List<DbRow>) -> Unit) {
        val selected = selectedRows
        val values = selected.map { it.values.toMutableList() }
        val missing = ArrayDeque<Pair<Int, Int>>()
        values.forEachIndexed { r, row -> row.forEachIndexed { c, v -> if (v.isTruncated) missing += r to c } }
        fun next() {
            val (r, c) = missing.removeFirstOrNull() ?: run {
                if (values.any { row -> row.any { it.isTruncated } }) PeepholeNotifications.error(project, "Some values are too large and were cut")
                return block(selected.mapIndexed { i, row -> DbRow(row.key, values[i]) })
            }
            withFull(selected[r], columns[c], values[r][c]) {
                values[r][c] = it
                next()
            }
        }
        next()
    }

    private fun copyRows(render: (List<String>, List<DbRow>) -> String) = withFullRows { copy(render(columns.map { c -> c.name }, it)) }

    private fun copy(text: String) = CopyPasteManager.getInstance().setContents(StringSelection(text))

    private fun createMenu() = DefaultActionGroup().apply {
        val hasCell = { selected() != null }
        add(action("Copy Value", AllIcons.Actions.Copy, hasCell) { copySelection() })
        add(action("Copy JSON (Formatted)", AllIcons.Json.Object, { selectedIsJson() }) { copyValue { Json.reformatOrNull(DbText.plain(it)) } })
        add(action("Copy JSON (Compact)", null, { selectedIsJson() }) { copyValue { Json.reformatOrNull(DbText.plain(it), pretty = false) } })
        add(Separator.getInstance())
        add(action("Copy Row as JSON", null, hasCell) { copyRows(DbText::toJson) })
        add(action("Copy Row as CSV", null, hasCell) { copyRows(DbText::toCsv) })
        add(action("Copy Row as SQL INSERT", null, hasCell) { copyRows { c, r -> DbText.toInserts(source?.tableName ?: "table_name", c, r) } })
        add(action("Copy Column Name", null, hasCell) { selected()?.let { copy(it.second.name) } })
        if (source != null) {
            add(Separator.getInstance())
            add(action("Edit Value…", AllIcons.Actions.Edit, { canEditSelected() }) { editSelected() })
            add(action("Set to NULL", null, {
                canEditSelected() && selected()?.let { !it.second.notNull && it.third != DbValue.Null } == true
            }) { selected()?.let { (row, column, _) -> source.save(row, column, DbValue.Null) } })
            source.extraRowActions().forEach { add(it) }
        }
    }

    private inner class CellRenderer : ColoredTableCellRenderer() {
        override fun customizeCellRenderer(table: JTable, value: Any?, selected: Boolean, hasFocus: Boolean, row: Int, column: Int) {
            val v = rows.getOrNull(row)?.values?.getOrNull(column) ?: return
            val text = DbText.display(v)
            when {
                v == DbValue.Null || v is DbValue.Blob -> append(text, SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES)
                json[row][column] -> {
                    icon = AllIcons.Json.Object
                    append(text, Format.attrs(Format.WEBSOCKET))
                }
                else -> append(text)
            }
        }
    }

    companion object {
        fun action(text: String, icon: Icon?, enabled: () -> Boolean, perform: () -> Unit): AnAction = object : DumbAwareAction(text, null, icon) {
            override fun actionPerformed(e: AnActionEvent) = perform()
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = enabled()
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        }
    }
}
