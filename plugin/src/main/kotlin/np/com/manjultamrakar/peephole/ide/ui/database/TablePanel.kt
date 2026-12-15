package np.com.manjultamrakar.peephole.ide.ui.database

import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.MessageDialogBuilder
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.JBColor
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.ide.service.InspectorProjectService
import np.com.manjultamrakar.peephole.ide.ui.Format
import np.com.manjultamrakar.peephole.ide.ui.PeepholeNotifications
import np.com.manjultamrakar.peephole.ide.ui.database.RowsGrid.Companion.action
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JPanel
import javax.swing.Timer
import javax.swing.event.DocumentEvent

/** Browses and edits one table, a page at a time. */
internal class TablePanel(private val project: Project) : JPanel(BorderLayout()), Disposable {
    private val service = project.service<InspectorProjectService>()

    private var database: DbInfo? = null
    private var table: DbTable? = null
    private var offset = 0L
    private var total = 0L
    private var orderBy: String? = null
    private var descending = false
    private var autoRefresh = false

    /** Identifies the latest load; replies to older ones are dropped. */
    private var generation = 0
    private var loading = false

    private val search = SearchTextField(false).apply { textEditor.emptyText.text = "Search in all columns" }
    private val status = JBLabel().apply { border = JBUI.Borders.emptyLeft(6) }
    private val searchTimer = Timer(300) { load(resetPage = true) }.apply { isRepeats = false }
    private val refreshTimer = Timer(2_000) {
        if (autoRefresh && isShowing && !loading && !grid.isEditing && service.supportsDatabase) load()
    }

    private val deleteAction = action("Delete Rows", AllIcons.General.Remove, { canEdit() && grid.selectedRows.isNotEmpty() }) { deleteSelected() }

    private val grid: RowsGrid = RowsGrid(project, object : RowsGrid.Source {
        override val tableName get() = table?.name
        override val readOnlyReason get() = this@TablePanel.readOnlyReason()
        override fun loadFull(row: DbRow, column: DbColumn, onValue: (DbValue) -> Unit) {
            val (db, t) = target() ?: return
            service.request(DbRequest.Cell(db, t, row.key, column.name)) { result ->
                if (result is DbResult.Cell) onValue(result.value) else fail(result)
            }
        }
        override fun save(row: DbRow, column: DbColumn, value: DbValue) {
            val (db, t) = target() ?: return
            modify(DbRequest.Update(db, t, row.key, column.name, value))
        }
        override fun headerClicked(column: DbColumn) {
            when {
                orderBy != column.name -> {
                    orderBy = column.name
                    descending = false
                }
                !descending -> descending = true
                else -> {
                    orderBy = null
                    descending = false
                }
            }
            load(resetPage = true)
        }
        override fun extraRowActions(): List<AnAction> = listOf(deleteAction)
    })

    init {
        val actions = DefaultActionGroup().apply {
            add(action("Refresh", AllIcons.Actions.Refresh, { table != null }) { load() })
            add(object : DumbAwareToggleAction("Auto-Refresh", "Reload every 2 seconds to follow changes made by the app", AllIcons.Actions.BuildAutoReloadChanges) {
                override fun isSelected(e: AnActionEvent) = autoRefresh
                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    autoRefresh = state
                }
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
            })
            add(Separator.getInstance())
            add(action("Add Row…", AllIcons.General.Add, { canEdit() }) { addRow() })
            add(deleteAction)
            add(Separator.getInstance())
            add(action("Previous Page", AllIcons.Actions.Back, { offset > 0 }) { page(-1) })
            add(action("Next Page", AllIcons.Actions.Forward, { offset + PAGE_SIZE < total }) { page(1) })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("PeepholeTable", actions, true)
        toolbar.targetComponent = this
        add(JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineBottom(JBColor.border())
            add(toolbar.component, BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply {
                add(search.apply { preferredSize = JBUI.size(240, preferredSize.height) })
                add(status)
            }, BorderLayout.CENTER)
        }, BorderLayout.NORTH)
        add(grid, BorderLayout.CENTER)
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = searchTimer.restart()
        })
        refreshTimer.start()
        show(null, null)
    }

    fun show(database: DbInfo?, table: DbTable?) {
        val same = database?.name == this.database?.name && table?.name == this.table?.name
        this.database = database
        this.table = table
        if (!same) {
            offset = 0
            total = 0
            orderBy = null
            descending = false
            search.text = ""
            searchTimer.stop()
            grid.show(table?.columns.orEmpty(), emptyList())
        }
        if (table == null) {
            generation++
            loading = false
            grid.setEmptyText("Select a table to see its rows")
            setStatus("")
        } else {
            load()
        }
    }

    fun reload() {
        if (table != null) load()
    }

    private fun target(): Pair<String, String>? = (database?.name ?: return null) to (table?.name ?: return null)

    private fun readOnlyReason(): String? = database?.readOnlyReason ?: if (table?.isView == true) "Views can't be edited" else null

    private fun canEdit() = table != null && service.supportsDatabase && readOnlyReason() == null

    private fun page(direction: Int) {
        offset = (offset + direction * PAGE_SIZE).coerceAtLeast(0)
        load()
    }

    private fun load(resetPage: Boolean = false) {
        val (db, name) = target() ?: return
        val shownTable = table ?: return
        if (resetPage) offset = 0
        val request = DbRequest.Rows(db, name, offset, PAGE_SIZE, orderBy, descending, search.text.takeIf { it.isNotEmpty() })
        val current = ++generation
        loading = true
        service.request(request) { result ->
            if (current != generation) return@request
            loading = false
            // Toolbar buttons depend on the result, and nothing else tells the IDE to update them.
            ActivityTracker.getInstance().inc()
            if (result !is DbResult.Rows) return@request fail(result)
            total = result.total
            if (result.rows.isEmpty() && offset > 0) {
                // The last page disappeared, e.g. after deleting its rows.
                offset = if (total == 0L) 0 else (total - 1) / PAGE_SIZE * PAGE_SIZE
                return@request load()
            }
            // Don't pull the rug out from under an edit that started meanwhile.
            if (grid.isEditing) return@request
            if (result.rows.any { it.values.size != shownTable.columns.size }) {
                return@request setStatus("The structure of $name changed. Refresh the list of tables.", error = true)
            }
            grid.show(shownTable.columns, result.rows, orderBy, descending)
            grid.setEmptyText(if (request.search != null) "No rows match the search" else "No rows")
            setStatus(buildString {
                append(if (total == 0L) "0 rows" else "${offset + 1}–${offset + result.rows.size} of $total rows")
                readOnlyReason()?.let { append("  ·  Read-only: $it") }
            })
        }
    }

    private fun modify(request: DbRequest) = service.request(request) { result ->
        if (result !is DbResult.Changed) fail(result)
        load()
    }

    private fun addRow() {
        val (db, name) = target() ?: return
        val dialog = InsertRowDialog(project, table ?: return)
        if (dialog.showAndGet()) modify(DbRequest.Insert(db, name, dialog.values))
    }

    private fun deleteSelected() {
        val (db, name) = target() ?: return
        val keys = grid.selectedRows.map { it.key }
        if (keys.isEmpty()) return
        val what = if (keys.size == 1) "1 row" else "${keys.size} rows"
        if (MessageDialogBuilder.yesNo("Delete Rows", "Delete $what from $name?").yesText("Delete").noText("Cancel").ask(project)) {
            modify(DbRequest.Delete(db, name, keys))
        }
    }

    private fun fail(result: DbResult) {
        val message = (result as? DbResult.Error)?.message ?: "Unexpected reply from the app"
        // Auto-refresh would repeat a notification every 2 seconds.
        if (autoRefresh || !isShowing) setStatus(message, error = true) else {
            setStatus("", error = true)
            PeepholeNotifications.error(project, message)
        }
    }

    private fun setStatus(text: String, error: Boolean = false) {
        status.text = text
        status.toolTipText = text.ifEmpty { null }
        status.foreground = if (error) Format.SERVER_ERROR else JBUI.CurrentTheme.ContextHelp.FOREGROUND
    }

    override fun dispose() {
        searchTimer.stop()
        refreshTimer.stop()
    }

    private companion object {
        const val PAGE_SIZE = 100
    }
}
