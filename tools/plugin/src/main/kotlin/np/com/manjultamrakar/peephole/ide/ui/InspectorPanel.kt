package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTabbedPane
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.ide.service.InspectorProjectService
import np.com.manjultamrakar.peephole.ide.settings.InspectorSettings
import np.com.manjultamrakar.peephole.ide.ui.database.DatabasePanel
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JList
import javax.swing.JPanel

private data class DeviceItem(val serial: String, val label: String, val online: Boolean, val appCount: Int, val needsApproval: Boolean = false)
private data class AppItem(val processName: String, val running: Boolean)

internal class InspectorPanel(private val project: Project) : SimpleToolWindowPanel(true, true), Disposable {
    private val service = project.service<InspectorProjectService>()
    private val settings get() = InspectorSettings.getInstance().state

    private val deviceCombo = ComboBox<DeviceItem>().apply {
        renderer = object : SimpleListCellRenderer<DeviceItem>() {
            override fun customize(list: JList<out DeviceItem>, item: DeviceItem?, index: Int, selected: Boolean, hasFocus: Boolean) {
                text = when {
                    item == null -> "No devices"
                    item.needsApproval -> "${item.label}  (not allowed yet)"
                    !item.online -> "${item.label}  (offline)"
                    item.appCount > 0 -> "${item.label}  ·  ${item.appCount} app${if (item.appCount == 1) "" else "s"}"
                    else -> item.label
                }
            }
        }
        prototypeDisplayValue = DeviceItem("", "Pixel 8 Pro API 35 · Android 15  ·  2 apps", true, 0)
    }
    private val appCombo = ComboBox<AppItem>().apply {
        renderer = object : SimpleListCellRenderer<AppItem>() {
            override fun customize(list: JList<out AppItem>, item: AppItem?, index: Int, selected: Boolean, hasFocus: Boolean) {
                text = when {
                    item == null -> "No inspectable apps"
                    item.running -> item.processName
                    else -> "${item.processName}  (not running)"
                }
            }
        }
        prototypeDisplayValue = AppItem("com.example.application.debug", true)
    }
    private val statusLabel = JBLabel().apply { border = JBUI.Borders.emptyLeft(8) }

    private var updatingCombos = false

    private val asked = HashSet<String>()

    init {
        val selectionRow = JPanel(FlowLayout(FlowLayout.LEFT, 4, 2)).apply {
            add(JBLabel("Device:"))
            add(deviceCombo)
            add(JBLabel("App:").apply { border = JBUI.Borders.emptyLeft(6) })
            add(appCombo)
            add(statusLabel)
        }
        val network = NetworkPanel(project)
        val database = DatabasePanel(project)
        Disposer.register(this, network)
        Disposer.register(this, database)
        val tabs = JBTabbedPane().apply {
            tabComponentInsets = JBUI.emptyInsets()
            addTab("Network", network)
            addTab("Database", database)
        }
        setContent(JPanel(BorderLayout()).apply {
            add(selectionRow, BorderLayout.NORTH)
            add(tabs, BorderLayout.CENTER)
        })

        deviceCombo.addActionListener { if (!updatingCombos) onDeviceChosen() }
        appCombo.addActionListener { if (!updatingCombos) onAppChosen() }
        service.addListener(object : InspectorClient.Listener {
            override fun devicesChanged(snapshot: DeviceSnapshot) = onDevices(snapshot)
            override fun connectionChanged(status: ConnectionStatus) = onStatus(status)
        }, this)

        onDevices(service.snapshot)
        onStatus(service.status)
    }

    fun setVisibleInIde(visible: Boolean) = service.setPollingFast(visible)

    private fun askAboutNewDevices(snapshot: DeviceSnapshot) {
        val waiting = snapshot.devices.filter { it.needsApproval }
        asked.retainAll(waiting.map { it.serial }.toSet())
        waiting.filter { asked.add(it.serial) }.forEach { device ->
            PeepholeNotifications.ask(project, "${device.displayName} wants to send its network traffic to Peephole.", "Allow") {
                service.approve(device.serial)
            }
        }
    }

    private fun onDevices(snapshot: DeviceSnapshot) {
        askAboutNewDevices(snapshot)
        val current = service.currentKey
        val selectedSerial = (deviceCombo.selectedItem as? DeviceItem)?.serial ?: current?.serial ?: settings.lastSerial
        val items = snapshot.devices.map { DeviceItem(it.serial, it.displayName, it.isOnline, it.apps.size, it.needsApproval) }.toMutableList()
        if (current != null && items.none { it.serial == current.serial }) items += DeviceItem(current.serial, current.serial, false, 0)

        updatingCombos = true
        try {
            if (items != (0 until deviceCombo.itemCount).map { deviceCombo.getItemAt(it) }) {
                deviceCombo.removeAllItems()
                items.forEach { deviceCombo.addItem(it) }
            }
            val pick = items.firstOrNull { it.serial == selectedSerial }
                ?: items.firstOrNull { it.online && it.appCount > 0 }
                ?: items.firstOrNull()
            deviceCombo.selectedItem = pick
        } finally {
            updatingCombos = false
        }
        updateApps(snapshot)
    }

    private fun updateApps(snapshot: DeviceSnapshot = service.snapshot) {
        val device = deviceCombo.selectedItem as? DeviceItem
        val current = service.currentKey
        val running = snapshot.devices.firstOrNull { it.serial == device?.serial }?.apps.orEmpty()
        val items = running.map { AppItem(it, true) }.toMutableList()
        if (current != null && current.serial == device?.serial && running.none { it == current.processName }) {
            items.add(0, AppItem(current.processName, false))
        }
        val previous = appCombo.selectedItem as? AppItem
        updatingCombos = true
        try {
            if (items != (0 until appCombo.itemCount).map { appCombo.getItemAt(it) }) {
                appCombo.removeAllItems()
                items.forEach { appCombo.addItem(it) }
            }
            val preferred = when {
                current != null && current.serial == device?.serial -> current.processName
                previous != null -> previous.processName
                else -> settings.lastProcess
            }
            appCombo.selectedItem = items.firstOrNull { it.processName == preferred }
                ?: if (settings.autoConnect) items.firstOrNull { it.running } else null
        } finally {
            updatingCombos = false
        }
        onAppChosen()
    }

    private fun onDeviceChosen() = updateApps()

    private fun onAppChosen() {
        val device = deviceCombo.selectedItem as? DeviceItem
        val app = appCombo.selectedItem as? AppItem
        val key = if (device != null && app != null) SessionKey(device.serial, app.processName) else null
        if (key == null && service.currentKey != null && service.currentKey?.serial == device?.serial) return
        if (key != null && key != service.currentKey) {
            service.select(key)
        } else if (key == null && device != null && service.currentKey != null) {
            service.select(null)
        }
    }

    private fun onStatus(status: ConnectionStatus) {
        val (text, color) = when (status.state) {
            ConnectionState.CONNECTED -> "● Connected${status.message?.let { " · $it" } ?: ""}" to Format.SUCCESS
            ConnectionState.CONNECTING -> "Connecting…" to JBColor.GRAY
            ConnectionState.WAITING -> "○ ${status.message ?: "Waiting for the app…"}" to JBColor.GRAY
            ConnectionState.INCOMPATIBLE -> "⚠ ${status.message}" to Format.SERVER_ERROR
            ConnectionState.CLOSED -> "" to JBColor.GRAY
        }
        statusLabel.text = text
        statusLabel.foreground = color
    }

    override fun dispose() = Unit
}

internal object PeepholeNotifications {
    private fun group() = NotificationGroupManager.getInstance().getNotificationGroup("Peephole")
    fun info(project: Project, text: String) = group().createNotification(text, NotificationType.INFORMATION).notify(project)
    fun ask(project: Project, text: String, action: String, onAction: () -> Unit) = group()
        .createNotification(text, NotificationType.INFORMATION)
        .addAction(NotificationAction.createSimpleExpiring(action, onAction))
        .notify(project)
    fun error(project: Project, text: String) = group().createNotification(text, NotificationType.ERROR).notify(project)
}
