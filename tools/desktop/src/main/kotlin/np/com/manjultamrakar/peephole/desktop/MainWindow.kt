package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.transport.hub.HubSettings

@Composable
fun MainWindow(state: AppState) = Column(Modifier.fillMaxSize()) {
    var screen by remember { mutableStateOf("Network") }
    var dialog by remember { mutableStateOf<String?>(null) }
    Bar {
        AppPicker(state)
        ConnectionLabel(state)
        Box(Modifier.weight(1f))
        Tabs(listOf("Network", "Database"), screen) { screen = it }
        Box(Modifier.weight(1f))
        Action("Refresh") { state.refresh() }
        Action("Connect") { dialog = "Connect" }
        Action("Settings") { dialog = "Settings" }
    }
    state.snapshot.devices.filter { it.needsApproval && it.serial !in state.ignored }.forEach { device ->
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 12.dp, vertical = 5.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text("${device.displayName} wants to send its network traffic to Peephole.", Modifier.weight(1f))
            Action("Not now") { state.ignored += device.serial }
            Action("Allow", primary = true) { state.approve(device.serial) }
        }
    }
    if (screen == "Network") NetworkScreen(state) else DatabaseScreen(state)

    when (dialog) {
        "Connect" -> Panel("Connect an app or a coding agent", { dialog = null }) { ConnectHelp() }
        "Settings" -> Panel("Settings", { dialog = null }) { Settings(state) }
    }
}

@Composable
private fun AppPicker(state: AppState) {
    val names = state.snapshot.devices.associate { it.serial to it.displayName }
    val apps = state.snapshot.devices.flatMap { d -> d.apps.map { SessionKey(d.serial, it) } }
    val current = state.key
    Picker(
        when {
            current != null -> listOfNotNull(current.processName, names[current.serial]).joinToString("  ·  ")
            apps.isNotEmpty() -> "Choose an app"
            else -> "No apps"
        },
        apps,
        option = {
            Label(it.processName, bold = it == current)
            Label(names[it.serial].orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    ) { state.select(it) }
}

@Composable
private fun ConnectionLabel(state: AppState) {
    val status = state.status
    if (status.key == null) return
    val color = when (status.state) {
        ConnectionState.CONNECTED -> LocalSignals.current.success
        ConnectionState.INCOMPATIBLE -> LocalSignals.current.serverError
        else -> MaterialTheme.colorScheme.outline
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Label(status.message ?: "Connecting…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Panel(title: String, onClose: () -> Unit, content: @Composable () -> Unit) = Dialog(onDismissRequest = onClose) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.width(560.dp).heightIn(max = 620.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(18.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(title, Modifier.weight(1f), bold = true)
            Action("Close", onClick = onClose)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun ConnectHelp() {
    val commands = remember { agentCommand() }
    Section("Android", "Add the Peephole library to your debug build and run it on an emulator or a device connected with adb. It then shows up by itself.")
    Section("iOS", "Add the Peephole Swift package and call Peephole.start() first thing in the app. Simulators connect by themselves. Real devices also need your computer's address, and “Allow real devices” in Settings.")
    Section("React Native and Expo", "Install react-native-peephole and import 'react-native-peephole/auto' first in the app's entry file. It works in Expo Go too. Phones on Wi-Fi also need “Allow real devices” in Settings.")
    Section("Flutter", "Add the peephole_flutter package and call Peephole.start() first thing in main(). Real iPhones need the same as for iOS.")
    Section("Coding agents", "Agents can read the captured traffic and databases through Peephole's MCP server. Databases are read-only unless you add --allow-writes. For Claude Code, run:")
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(5.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionContainer(Modifier.weight(1f)) { Text(commands, style = smallMono) }
        Action("Copy") { copyText(commands) }
    }
    Hint("Other clients: use the same program with the argument “mcp”, over standard input and output.")
}

private fun agentCommand(): String {
    val program = System.getProperty("jpackage.app-path") ?: "/path/to/Peephole"
    return "claude mcp add peephole -- \"$program\" mcp"
}

@Composable
private fun Section(title: String, text: String) = Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Label(title, bold = true)
    Text(text)
}

@Composable
private fun Settings(state: AppState) {
    val hub = remember { HubSettings() }
    var wifi by remember { mutableStateOf(hub.wifiEnabled) }
    var adb by remember { mutableStateOf(state.preferences.adbPath) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(wifi, {
            wifi = it
            hub.wifiEnabled = it
            state.refresh()
        })
        Text("Allow real devices on this network to connect")
    }
    Hint("Simulators always can. Every new device must be allowed first. Traffic is sent unencrypted, so use a network you trust. Also applies to Android Studio.")
    Label("adb executable or Android SDK", bold = true)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Field(adb, { adb = it }, "Found automatically", Modifier.weight(1f))
        Action("Save", enabled = adb != state.preferences.adbPath, primary = true) {
            state.preferences.adbPath = adb.trim()
            adb = adb.trim()
            state.refresh()
        }
    }
}
