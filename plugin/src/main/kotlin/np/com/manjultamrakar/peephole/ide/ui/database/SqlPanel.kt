package np.com.manjultamrakar.peephole.ide.ui.database

import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.JBColor
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.ide.service.InspectorProjectService
import np.com.manjultamrakar.peephole.ide.ui.Format
import np.com.manjultamrakar.peephole.ide.ui.database.RowsGrid.Companion.action
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JPanel
import javax.swing.KeyStroke

/** Runs custom SQL and shows its result. */
internal class SqlPanel(
    private val project: Project,
    /** Called after statements that may have changed data or the schema. */
    private val onModified: (database: String) -> Unit,
) : JPanel(BorderLayout()) {
    private val service = project.service<InspectorProjectService>()
    private val editor = textEditor(project, "", "sql").apply {
        setPlaceholder("SELECT * FROM …   (several statements separated by ; run in one transaction)")
        setShowPlaceholderWhenFocused(true)
    }
    private val databases = ComboBox<DbInfo>().apply {
        renderer = SimpleListCellRenderer.create("No databases") { it.name }
    }
    private val status = JBLabel().apply { border = JBUI.Borders.empty(3, 6) }
    private val grid = RowsGrid(project, null).apply { setEmptyText("Run a query to see its result") }
    private var running = false

    init {
        val modifier = if (SystemInfo.isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK
        val shortcut = if (SystemInfo.isMac) "⌘↩" else "Ctrl+Enter"
        val run = action("Run ($shortcut)", AllIcons.Actions.Execute, { !running && service.supportsDatabase && databases.selectedItem != null }) { run() }
        run.templatePresentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        run.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, modifier)), editor)
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "PeepholeSql",
            DefaultActionGroup(run, action("History", AllIcons.Vcs.History, { history().isNotEmpty() }) { showHistory() }),
            true,
        )
        toolbar.targetComponent = this
        add(JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineBottom(JBColor.border())
            add(toolbar.component, BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply {
                add(JBLabel("Database:"))
                add(databases)
            }, BorderLayout.CENTER)
        }, BorderLayout.NORTH)
        add(OnePixelSplitter(true, 0.35f).apply {
            firstComponent = editor
            secondComponent = JPanel(BorderLayout()).apply {
                add(status, BorderLayout.NORTH)
                add(grid, BorderLayout.CENTER)
            }
        }, BorderLayout.CENTER)
    }

    fun setDatabases(list: List<DbInfo>) {
        val selected = (databases.selectedItem as? DbInfo)?.name
        databases.removeAllItems()
        list.filter { it.unavailableReason == null }.forEach { databases.addItem(it) }
        selected?.let(::selectDatabase)
    }

    fun selectDatabase(name: String) {
        (0 until databases.itemCount).map { databases.getItemAt(it) }.firstOrNull { it.name == name }?.let { databases.selectedItem = it }
    }

    fun setSql(sql: String) {
        editor.text = sql
        editor.requestFocusInWindow()
    }

    /** Runs the selected text, or everything. */
    private fun run() {
        val database = (databases.selectedItem as? DbInfo)?.name ?: return
        val sql = editor.editor?.selectionModel?.selectedText?.takeIf { it.isNotBlank() } ?: editor.text
        if (sql.isBlank() || running) return
        remember(editor.text)
        running = true
        setStatus("Running…")
        service.request(DbRequest.Execute(database, sql, MAX_ROWS)) { result ->
            running = false
            ActivityTracker.getInstance().inc()
            when (result) {
                is DbResult.Executed -> {
                    grid.show(result.columns.orEmpty().map { DbColumn(it, "") }, result.rows)
                    grid.setEmptyText(if (result.columns == null) "The statement returned no result set" else "No rows")
                    setStatus(listOfNotNull(
                        if (result.columns != null) count(result.rows.size, "row") + if (result.truncated) " (more available, add a LIMIT / OFFSET)" else "" else null,
                        if (result.changes > 0 || (result.modified && result.columns == null)) count(result.changes, "row") + " changed" else null,
                        if (result.statements > 1) "${result.statements} statements" else null,
                        Format.duration(result.durationMs),
                    ).joinToString(" · "))
                    if (result.modified) onModified(database)
                }
                is DbResult.Error -> {
                    grid.show(emptyList(), emptyList())
                    grid.setEmptyText("")
                    setStatus(result.message, error = true)
                }
                else -> setStatus("Unexpected reply from the app", error = true)
            }
        }
    }

    /** A request whose app was deselected never reports back. */
    fun reset() {
        running = false
        grid.show(emptyList(), emptyList())
        grid.setEmptyText("Run a query to see its result")
        setStatus("")
    }

    private fun count(n: Int, noun: String) = "$n $noun" + if (n == 1) "" else "s"

    private fun setStatus(text: String, error: Boolean = false) {
        status.text = text
        status.toolTipText = text.ifEmpty { null }
        status.foreground = if (error) Format.SERVER_ERROR else JBUI.CurrentTheme.ContextHelp.FOREGROUND
    }

    // ---- history ----

    private fun history(): List<String> = PropertiesComponent.getInstance(project).getList(HISTORY_KEY).orEmpty()

    private fun remember(sql: String) {
        PropertiesComponent.getInstance(project).setList(HISTORY_KEY, (listOf(sql.trim()) + history()).distinct().take(MAX_HISTORY))
    }

    private fun showHistory() {
        JBPopupFactory.getInstance().createPopupChooserBuilder(history())
            .setTitle("SQL History")
            .setRenderer(SimpleListCellRenderer.create("") { StringUtil.shortenTextWithEllipsis(it.replace(Regex("\\s+"), " "), 100, 0) })
            .setNamerForFiltering { it }
            .setItemChosenCallback { setSql(it) }
            .createPopup()
            .showUnderneathOf(databases)
    }

    private companion object {
        const val MAX_ROWS = 1000
        const val MAX_HISTORY = 50
        const val HISTORY_KEY = "np.com.manjultamrakar.peephole.sqlHistory"
    }
}
