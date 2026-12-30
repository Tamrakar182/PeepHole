package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.JBColor
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.export.CurlExporter
import np.com.manjultamrakar.peephole.engine.export.HarExporter
import np.com.manjultamrakar.peephole.engine.export.HttpTextExporter
import np.com.manjultamrakar.peephole.engine.TOOLS_VERSION
import np.com.manjultamrakar.peephole.engine.model.EntryFilter
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.StatusFilter
import np.com.manjultamrakar.peephole.engine.model.StoreChanges
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.ide.service.InspectorProjectService
import np.com.manjultamrakar.peephole.ide.settings.InspectorConfigurable
import np.com.manjultamrakar.peephole.ide.settings.InspectorSettings
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.datatransfer.StringSelection
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.RowFilter
import javax.swing.SortOrder
import javax.swing.event.DocumentEvent
import javax.swing.table.TableRowSorter

internal class NetworkPanel(private val project: Project) : SimpleToolWindowPanel(true, true), Disposable {
    private val service = project.service<InspectorProjectService>()
    private val settings get() = InspectorSettings.getInstance().state

    private val search = SearchTextField(false).apply { textEditor.emptyText.text = "Filter by URL, operation, status or body" }
    private val restBox = JBCheckBox("REST", true)
    private val graphqlBox = JBCheckBox("GraphQL", true)
    private val wsBox = JBCheckBox("WebSocket", true)
    private val statusFilter = ComboBox(StatusFilter.entries.toTypedArray())
    private val speedBox = ComboBox(NetworkSpeed.entries.toTypedArray()).apply {
        renderer = TextListCellRenderer("") { if (it.details.isEmpty()) it.label else "${it.label} (${it.details})" }
    }

    private val model = EntriesTableModel()
    private val sorter = TableRowSorter(model)
    private val table = JBTable(model).apply {
        rowSorter = sorter
        setShowGrid(false)
        selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
        autoCreateRowSorter = false
        val renderer = EntryCellRenderer(this@NetworkPanel.model)
        Column.entries.forEachIndexed { i, c ->
            columnModel.getColumn(i).preferredWidth = c.width
            columnModel.getColumn(i).cellRenderer = renderer
        }
    }
    private val details = DetailsPanel(project)

    private var shownKey: SessionKey? = null

    init {
        val filterRow = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply {
            add(search.apply { preferredSize = JBUI.size(320, preferredSize.height) })
            add(restBox)
            add(graphqlBox)
            add(wsBox)
            add(statusFilter)
            add(speedBox)
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("Peephole", createActions(), true)
        toolbar.targetComponent = this
        val header = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.customLineBottom(JBColor.border())
            add(toolbar.component, BorderLayout.WEST)
            add(filterRow, BorderLayout.CENTER)
        }

        val splitter = OnePixelSplitter(false, 0.55f).apply {
            firstComponent = ScrollPaneFactory.createScrollPane(table, true)
            secondComponent = details
        }
        val content = JPanel(BorderLayout()).apply {
            add(header, BorderLayout.NORTH)
            add(splitter, BorderLayout.CENTER)
        }
        setContent(content)

        PopupHandler.installPopupMenu(table, createContextMenu(), "PeepholePopup")
        table.selectionModel.addListSelectionListener { e -> if (!e.valueIsAdjusting) details.showEntry(selectedEntry()) }
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = applyFilter()
        })
        listOf(restBox, graphqlBox, wsBox).forEach { it.addActionListener { applyFilter() } }
        statusFilter.addActionListener { applyFilter() }
        speedBox.addActionListener { (speedBox.selectedItem as? NetworkSpeed)?.let { service.speed = it } }

        service.addListener(object : InspectorClient.Listener {
            override fun devicesChanged(snapshot: DeviceSnapshot) = updateEmptyText()
            override fun connectionChanged(status: ConnectionStatus) {
                updateSpeed()
                if (status.key != shownKey) showSession(status.key) else updateEmptyText()
            }
            override fun entriesChanged(changes: StoreChanges) = onEntries(changes)
        }, this)

        showSession(service.currentKey)
        updateSpeed()
    }

    private fun updateSpeed() {
        speedBox.selectedItem = service.speed
        speedBox.isEnabled = service.supportsThrottling
        speedBox.toolTipText = when {
            service.supportsThrottling -> "Slow down the app's HTTP calls"
            service.status.state == ConnectionState.CONNECTED -> "Update the Peephole library in the app to slow down its calls"
            else -> "Connect an app to slow down its calls"
        }
    }

    private fun showSession(key: SessionKey?) {
        shownKey = key
        val entries = key?.let { service.store.session(it).entries } ?: emptyList()
        model.setEntries(entries)
        if (sorter.sortKeys.isEmpty()) sorter.sortKeys = listOf(javax.swing.RowSorter.SortKey(Column.TIME.ordinal, SortOrder.ASCENDING))
        applyFilter()
        details.showEntry(selectedEntry())
        updateEmptyText()
    }

    private fun onEntries(changes: StoreChanges) {
        val key = shownKey ?: return
        val selected = selectedEntry()
        if (key in changes.reset) {
            model.setEntries(service.store.session(key).entries)
            reselect(selected)
        } else {
            val appended = changes.appended[key] ?: 0
            if (appended > 0) {
                val follow = settings.autoScroll && (selected == null || isLastRowSelected())
                val size = model.rowCount
                model.fireTableRowsInserted(size - appended, size - 1)
                if (follow) scrollToEnd()
            }
            if (changes.updated[key]?.isNotEmpty() == true) {
                if (model.rowCount > 0) model.fireTableRowsUpdated(0, model.rowCount - 1)
                reselect(selected)
            }
        }
        selectedEntry()?.let { if (changes.updated[key]?.contains(it.id) == true) details.showEntry(it) }
        updateEmptyText()
    }

    private fun isLastRowSelected() = table.selectedRow == table.rowCount - 1

    private fun scrollToEnd() {
        javax.swing.SwingUtilities.invokeLater {
            val last = table.rowCount - 1
            if (last >= 0) table.scrollRectToVisible(table.getCellRect(last, 0, true))
        }
    }

    private fun selectedEntry(): NetworkEntry? {
        val viewRow = table.selectedRow
        if (viewRow < 0) return null
        return model.entryAt(table.convertRowIndexToModel(viewRow))
    }

    private fun reselect(entry: NetworkEntry?) {
        entry ?: return
        val modelRow = model.entries.indexOf(entry)
        if (modelRow < 0) return
        val viewRow = table.convertRowIndexToView(modelRow)
        if (viewRow >= 0 && table.selectedRow != viewRow) table.selectionModel.setSelectionInterval(viewRow, viewRow)
    }

    private fun applyFilter() {
        val kinds = buildSet {
            if (restBox.isSelected) add(EntryKind.REST)
            if (graphqlBox.isSelected) add(EntryKind.GRAPHQL)
            if (wsBox.isSelected) add(EntryKind.WEBSOCKET)
        }
        val filter = EntryFilter(search.text, kinds, statusFilter.selectedItem as? StatusFilter ?: StatusFilter.ALL)
        val selected = selectedEntry()
        sorter.rowFilter = object : RowFilter<EntriesTableModel, Int>() {
            override fun include(entry: Entry<out EntriesTableModel, out Int>) = model.entryAt(entry.identifier)?.let(filter::matches) == true
        }
        reselect(selected)
    }

    private fun updateEmptyText() {
        val snapshot = service.snapshot
        val error = snapshot.error
        val empty = table.emptyText
        empty.clear()
        when {
            error != null -> {
                empty.appendLine(error)
                empty.appendLine("Open settings", com.intellij.ui.SimpleTextAttributes.LINK_ATTRIBUTES) { openSettings() }
            }
            !snapshot.available -> empty.appendLine("Looking for devices…")
            snapshot.devices.isEmpty() && service.currentKey == null -> empty.appendLine("No devices connected. Start an emulator, plug in a device, or run an iOS app that uses Peephole.")
            service.currentKey == null -> {
                empty.appendLine("No inspectable apps on this device.")
                empty.appendLine("Add the inspector library to your debug build and run the app.")
            }
            model.rowCount > 0 -> empty.appendLine("No calls match the filters")
            else -> empty.appendLine("Waiting for network traffic…")
        }
        table.repaint()
    }

    private fun createActions() = DefaultActionGroup().apply {
        add(object : DumbAwareToggleAction("Pause Recording", "Stop capturing new calls", AllIcons.Actions.Pause) {
            override fun isSelected(e: AnActionEvent) = !service.store.recording
            override fun setSelected(e: AnActionEvent, state: Boolean) {
                service.store.recording = !state
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareAction("Clear", "Clear captured calls for this app", AllIcons.Actions.GC) {
            override fun actionPerformed(e: AnActionEvent) {
                shownKey?.let { service.clear(it) }
                details.showEntry(null)
            }
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = model.rowCount > 0
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareToggleAction("Scroll to New Calls", null, AllIcons.RunConfigurations.Scroll_down) {
            override fun isSelected(e: AnActionEvent) = settings.autoScroll
            override fun setSelected(e: AnActionEvent, state: Boolean) {
                settings.autoScroll = state
                if (state) scrollToEnd()
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(Separator.getInstance())
        add(copyCurlAction())
        add(object : DumbAwareAction("Export HAR…", "Export the calls shown to an HTTP Archive file", AllIcons.ToolbarDecorator.Export) {
            override fun actionPerformed(e: AnActionEvent) = exportHar()
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = model.entries.any { it is HttpEntry }
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(Separator.getInstance())
        add(object : DumbAwareAction("Refresh Devices", null, AllIcons.Actions.Refresh) {
            override fun actionPerformed(e: AnActionEvent) {
                service.refreshDevices()
                service.reconnect()
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareAction("Settings…", null, AllIcons.General.Settings) {
            override fun actionPerformed(e: AnActionEvent) = openSettings()
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
    }

    private fun createContextMenu() = DefaultActionGroup().apply {
        add(copyCurlAction())
        add(object : DumbAwareAction("Copy URL", null, AllIcons.Actions.Copy) {
            override fun actionPerformed(e: AnActionEvent) {
                selectedEntry()?.let { copy(it.url) }
            }
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = selectedEntry() != null
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareAction("Copy Request", "Copy method, URL, headers and body", null) {
            override fun actionPerformed(e: AnActionEvent) {
                (selectedEntry() as? HttpEntry)?.request?.let { copy(HttpTextExporter.request(it)) }
            }
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = (selectedEntry() as? HttpEntry)?.request != null
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareAction("Copy Response", "Copy status line, headers and body", null) {
            override fun actionPerformed(e: AnActionEvent) {
                (selectedEntry() as? HttpEntry)?.response?.let { copy(HttpTextExporter.response(it)) }
            }
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = (selectedEntry() as? HttpEntry)?.response != null
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
        add(object : DumbAwareAction("Copy Response Body") {
            override fun actionPerformed(e: AnActionEvent) {
                (selectedEntry() as? HttpEntry)?.response?.body?.text?.let { copy(it) }
            }
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = (selectedEntry() as? HttpEntry)?.response?.body?.text != null
            }
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
        })
    }

    private fun copyCurlAction() = object : DumbAwareAction("Copy as cURL", "Copy the selected request as a cURL command", AllIcons.Actions.Copy) {
        override fun actionPerformed(e: AnActionEvent) {
            (selectedEntry() as? HttpEntry)?.request?.let { copy(CurlExporter.toCurl(it)) }
        }
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = (selectedEntry() as? HttpEntry)?.request != null
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private fun copy(text: String) = CopyPasteManager.getInstance().setContents(StringSelection(text))

    private fun openSettings() = ShowSettingsUtil.getInstance().showSettingsDialog(project, InspectorConfigurable::class.java)

    private fun exportHar() {
        val visible = (0 until table.rowCount).mapNotNull { model.entryAt(table.convertRowIndexToModel(it)) as? HttpEntry }
        if (visible.isEmpty()) return
        val dialog = FileChooserFactory.getInstance().createSaveFileDialog(FileSaverDescriptor("Export HAR", "Save captured calls as HAR", "har"), project)
        val target = dialog.save("network.har") ?: return
        try {
            target.file.writeText(HarExporter.toHar(visible, TOOLS_VERSION))
            PeepholeNotifications.info(project, "Exported ${visible.size} calls to ${target.file.name}")
        } catch (e: Exception) {
            PeepholeNotifications.error(project, "HAR export failed: ${e.message}")
        }
    }

    override fun dispose() {
        details.showEntry(null)
    }
}
