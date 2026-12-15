package np.com.manjultamrakar.peephole.ide.ui.database

import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.components.service
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.ide.model.SessionKey
import np.com.manjultamrakar.peephole.ide.service.ConnectionState
import np.com.manjultamrakar.peephole.ide.service.ConnectionStatus
import np.com.manjultamrakar.peephole.ide.service.InspectorProjectService
import np.com.manjultamrakar.peephole.ide.ui.Format
import np.com.manjultamrakar.peephole.ide.ui.database.RowsGrid.Companion.action
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbTable
import java.awt.BorderLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.HierarchyEvent
import javax.swing.JPanel
import javax.swing.JTree
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeWillExpandListener
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath
import javax.swing.tree.TreeSelectionModel

/** Databases, tables and columns of the selected app, next to the rows of a table and an SQL console. */
internal class DatabasePanel(project: Project) : JPanel(BorderLayout()), Disposable {
    private val service = project.service<InspectorProjectService>()

    private val root = DefaultMutableTreeNode()
    private val treeModel = DefaultTreeModel(root)
    private val tree = Tree(treeModel).apply {
        isRootVisible = false
        showsRootHandles = true
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        cellRenderer = NodeRenderer()
    }
    private val tablePanel = TablePanel(project)
    private val sqlPanel = SqlPanel(project, onModified = ::onModified)
    private val tabs = JBTabbedPane().apply {
        tabComponentInsets = JBUI.emptyInsets()
        addTab("Data", tablePanel)
        addTab("SQL", sqlPanel)
    }

    private var shownKey: SessionKey? = null
    /** Databases are only queried once the user opens this tab. */
    private var stale = true
    private var updatingTree = false

    /** Placeholder child that makes a database expandable before its tables are loaded. */
    private object Loading

    init {
        Disposer.register(this, tablePanel)
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "PeepholeDatabases",
            DefaultActionGroup(
                action("Refresh Databases", AllIcons.Actions.Refresh, { service.supportsDatabase }) { loadDatabases() },
                action("New Query", AllIcons.Actions.AddFile, { service.supportsDatabase }) { openQuery("") },
            ),
            true,
        )
        toolbar.targetComponent = this
        add(OnePixelSplitter(false, 0.2f).apply {
            firstComponent = JPanel(BorderLayout()).apply {
                add(toolbar.component.apply { border = JBUI.Borders.customLineBottom(JBColor.border()) }, BorderLayout.NORTH)
                add(ScrollPaneFactory.createScrollPane(tree, true), BorderLayout.CENTER)
            }
            secondComponent = tabs
        }, BorderLayout.CENTER)

        TreeSpeedSearch.installOn(tree, true) { path -> name((path.lastPathComponent as DefaultMutableTreeNode).userObject) }
        PopupHandler.installPopupMenu(tree, createMenu(), "PeepholeDatabasesPopup")
        tree.addTreeSelectionListener { if (!updatingTree) onNodeSelected() }
        tree.addTreeWillExpandListener(object : TreeWillExpandListener {
            override fun treeWillExpand(event: TreeExpansionEvent) {
                val node = event.path.lastPathComponent as DefaultMutableTreeNode
                if (!updatingTree && needsTables(node)) loadTables(node)
            }
            override fun treeWillCollapse(event: TreeExpansionEvent) = Unit
        })
        addHierarchyListener { e ->
            if (e.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L && isShowing && stale) loadDatabases()
        }
        service.addListener(object : InspectorProjectService.Listener {
            override fun connectionChanged(status: ConnectionStatus) = onStatus(status)
        }, this)
        onStatus(service.status)
    }

    private fun onStatus(status: ConnectionStatus) {
        if (status.key != shownKey) {
            shownKey = status.key
            setDatabases(emptyList())
            tablePanel.show(null, null)
            sqlPanel.reset()
        }
        if (status.state == ConnectionState.CONNECTED) {
            stale = true
            if (isShowing) loadDatabases()
        }
        updateEmptyText(status)
    }

    private fun updateEmptyText(status: ConnectionStatus = service.status) {
        val empty = tree.emptyText
        empty.clear()
        when {
            status.key == null -> empty.appendLine("Select an app to see its databases")
            status.state != ConnectionState.CONNECTED -> empty.appendLine("Waiting for the app…")
            !service.supportsDatabase -> {
                empty.appendLine("Not available for this app.")
                empty.appendLine("Update its Peephole library to 0.2.0 or newer.")
            }
            stale -> empty.appendLine("Loading…")
            else -> empty.appendLine("No databases")
        }
    }

    // ---- tree ----

    private fun loadDatabases() {
        if (!service.supportsDatabase) return updateEmptyText()
        service.request(DbRequest.ListDatabases) { result ->
            stale = false
            ActivityTracker.getInstance().inc()
            when (result) {
                is DbResult.Databases -> {
                    val expanded = databaseNodes().filter { tree.isExpanded(TreePath(it.path)) }.map { (it.userObject as DbInfo).name }.toSet()
                    val selected = selection()
                    setDatabases(result.databases)
                    updateEmptyText()
                    for (node in databaseNodes()) {
                        val db = node.userObject as DbInfo
                        val open = db.name in expanded || db.name == selected?.first || result.databases.size == 1
                        if (open && db.unavailableReason == null) loadTables(node, selectTable = selected?.takeIf { it.first == db.name }?.second)
                    }
                }
                is DbResult.Error -> {
                    tree.emptyText.clear()
                    tree.emptyText.appendLine(result.message)
                }
                else -> Unit
            }
        }
    }

    private fun databaseNodes() = root.children().asSequence().map { it as DefaultMutableTreeNode }.toList()

    private fun setDatabases(list: List<DbInfo>) {
        quietly {
            root.removeAllChildren()
            for (db in list) {
                root.add(DefaultMutableTreeNode(db).apply { if (db.unavailableReason == null) add(DefaultMutableTreeNode(Loading)) })
            }
            treeModel.reload()
        }
        sqlPanel.setDatabases(list)
    }

    private fun needsTables(node: DefaultMutableTreeNode) =
        node.userObject is DbInfo && (node.childCount == 1 && (node.firstChild as DefaultMutableTreeNode).userObject == Loading)

    private fun loadTables(node: DefaultMutableTreeNode, selectTable: String? = null) {
        val db = node.userObject as DbInfo
        service.request(DbRequest.ListTables(db.name)) { result ->
            if (node.parent == null) return@request // the list was reloaded meanwhile
            quietly {
                node.removeAllChildren()
                when (result) {
                    is DbResult.Tables -> result.tables.sortedBy { it.isSystem }.forEach { table ->
                        node.add(DefaultMutableTreeNode(table).apply { table.columns.forEach { add(DefaultMutableTreeNode(it)) } })
                    }
                    is DbResult.Error -> node.add(DefaultMutableTreeNode(result.message))
                    else -> Unit
                }
                treeModel.nodeStructureChanged(node)
                tree.expandPath(TreePath(node.path))
            }
            if (selectTable != null && result is DbResult.Tables) {
                val child = node.children().asSequence().map { it as DefaultMutableTreeNode }.firstOrNull { (it.userObject as? DbTable)?.name == selectTable }
                if (child != null) {
                    // Restores the selection without switching away from the SQL tab.
                    quietly { tree.selectionPath = TreePath(child.path) }
                    tablePanel.show(db, child.userObject as DbTable)
                } else {
                    tablePanel.show(null, null)
                }
            }
        }
    }

    private inline fun quietly(block: () -> Unit) {
        val before = updatingTree
        updatingTree = true
        try {
            block()
        } finally {
            updatingTree = before
        }
    }

    private fun selectedNode() = tree.selectionPath?.lastPathComponent as? DefaultMutableTreeNode

    private fun selectedDatabase(): DbInfo? =
        generateSequence(selectedNode()) { it.parent as? DefaultMutableTreeNode }.firstNotNullOfOrNull { it.userObject as? DbInfo }

    private fun selectedTable(): DbTable? =
        generateSequence(selectedNode()) { it.parent as? DefaultMutableTreeNode }.firstNotNullOfOrNull { it.userObject as? DbTable }

    private fun selection(): Pair<String, String>? = (selectedDatabase()?.name ?: return null) to (selectedTable()?.name ?: return null)

    private fun onNodeSelected() {
        val db = selectedDatabase() ?: return
        sqlPanel.selectDatabase(db.name)
        val table = selectedTable() ?: return
        tablePanel.show(db, table)
        tabs.selectedComponent = tablePanel
    }

    /** Custom SQL ran: the rows, and possibly the tables, are out of date. */
    private fun onModified(database: String) {
        val node = databaseNodes().firstOrNull { (it.userObject as DbInfo).name == database } ?: return
        loadTables(node, selectTable = selection()?.takeIf { it.first == database }?.second)
    }

    private fun openQuery(sql: String) {
        selectedDatabase()?.let { sqlPanel.selectDatabase(it.name) }
        tabs.selectedComponent = sqlPanel
        sqlPanel.setSql(sql)
    }

    private fun createMenu() = DefaultActionGroup().apply {
        val hasTable = { selectedTable() != null }
        add(action("Query in SQL Tab", AllIcons.Actions.Execute, hasTable) {
            selectedTable()?.let { openQuery("SELECT * FROM ${DbText.quoteName(it.name)} LIMIT 100") }
        })
        add(action("Copy Name", AllIcons.Actions.Copy, { name(selectedNode()?.userObject) != "" }) { copy(name(selectedNode()?.userObject)) })
        add(action("Copy CREATE Statement", null, { selectedTable()?.sql != null }) { selectedTable()?.sql?.let(::copy) })
        add(action("Copy File Path", null, { selectedDatabase()?.path != null }) { selectedDatabase()?.path?.let(::copy) })
    }

    private fun copy(text: String) = CopyPasteManager.getInstance().setContents(StringSelection(text))

    private fun name(o: Any?): String = when (o) {
        is DbInfo -> o.name
        is DbTable -> o.name
        is DbColumn -> o.name
        else -> ""
    }

    private class NodeRenderer : ColoredTreeCellRenderer() {
        override fun customizeCellRenderer(tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean) {
            val gray = SimpleTextAttributes.GRAYED_ATTRIBUTES
            toolTipText = null
            when (val o = (value as? DefaultMutableTreeNode)?.userObject) {
                is DbInfo -> {
                    icon = AllIcons.Nodes.DataSchema
                    append(o.name, if (o.unavailableReason == null) SimpleTextAttributes.REGULAR_ATTRIBUTES else gray)
                    append("  " + listOfNotNull(
                        o.kind,
                        o.size.takeIf { it >= 0 }?.let(Format::size),
                        when {
                            o.unavailableReason != null -> "unavailable"
                            o.readOnlyReason != null -> "read-only"
                            else -> null
                        },
                    ).joinToString(" · "), gray)
                    toolTipText = o.unavailableReason ?: o.readOnlyReason ?: o.path
                }
                is DbTable -> {
                    icon = AllIcons.Nodes.DataTables
                    append(o.name, if (o.isSystem) gray else SimpleTextAttributes.REGULAR_ATTRIBUTES)
                    if (o.isView) append("  view", gray)
                }
                is DbColumn -> {
                    icon = if (o.primaryKey > 0) AllIcons.Nodes.KeymapEditor else AllIcons.Nodes.DataColumn
                    append(o.name)
                    append("  " + listOfNotNull(
                        o.type.lowercase().ifEmpty { null },
                        if (o.primaryKey > 0) "primary key" else null,
                        if (o.notNull) "not null" else null,
                        if (o.generated) "generated" else null,
                        o.defaultValue?.let { "= $it" },
                    ).joinToString(" · "), gray)
                }
                Loading -> append("Loading…", gray)
                is String -> append(o, SimpleTextAttributes.ERROR_ATTRIBUTES)
            }
        }
    }

    override fun dispose() = Unit
}
