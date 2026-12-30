package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import np.com.manjultamrakar.peephole.engine.TOOLS_VERSION
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.transport.hub.HubSettings

val isMac = System.getProperty("os.name").startsWith("Mac")
val isWindows = System.getProperty("os.name").startsWith("Windows")
val SHORTCUT_KEY = if (isMac) "⌘" else "Ctrl"

@Composable
fun MainWindow(state: AppState, titleBar: Dp = 0.dp, dragArea: @Composable (@Composable () -> Unit) -> Unit = { it() }) = Row(Modifier.fillMaxSize()) {
    Rail(state, titleBar, dragArea)
    Column(Modifier.weight(1f).fillMaxHeight()) {
        dragArea { Header(state, titleBar) }
        Line()
        state.snapshot.devices.filter { it.needsApproval && it.serial !in state.ignored }.forEach { ApprovalRequest(state, it) }
        Box(Modifier.weight(1f)) {
            when (state.screen) {
                Screen.NETWORK -> NetworkScreen(state)
                Screen.DATABASE -> DatabaseScreen(state)
                Screen.CONNECT -> Page { ConnectHelp() }
                Screen.SETTINGS -> Page { Settings(state) }
                Screen.LICENSES -> LicensesScreen()
            }
        }
    }
}

fun handleShortcut(state: AppState, event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.key == Key.Escape && state.screen == Screen.NETWORK && state.selectedId != null) {
        state.selectedId = null
        return true
    }
    if (event.key == Key.Escape && state.screen == Screen.LICENSES) {
        state.screen = Screen.SETTINGS
        return true
    }
    if (!(if (isMac) event.isMetaPressed else event.isCtrlPressed)) return false
    when (event.key) {
        Key.One -> state.screen = Screen.NETWORK
        Key.Two -> state.screen = Screen.DATABASE
        Key.Comma -> state.screen = Screen.SETTINGS
        Key.F -> state.focusFilter()
        Key.R -> state.refresh()
        Key.K -> if (state.screen == Screen.NETWORK) state.clear() else return false
        else -> return false
    }
    return true
}

@Composable
private fun Rail(state: AppState, titleBar: Dp, dragArea: @Composable (@Composable () -> Unit) -> Unit) = Column(
    Modifier.width(84.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer),
    Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally,
) {
    dragArea { Box(Modifier.fillMaxWidth().height(titleBar + 10.dp)) }
    RailItem(state, Screen.NETWORK)
    RailItem(state, Screen.DATABASE)
    Box(Modifier.weight(1f))
    RailItem(state, Screen.CONNECT)
    RailItem(state, Screen.SETTINGS)
    Box(Modifier.height(6.dp))
}

@Composable
private fun RailItem(state: AppState, screen: Screen) {
    val colors = MaterialTheme.colorScheme
    val selected = state.screen == screen || screen == Screen.SETTINGS && state.screen == Screen.LICENSES
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pill = if (selected) colors.secondaryContainer else if (hovered) colors.onSurface.copy(alpha = 0.07f) else Color.Transparent
    Column(
        Modifier.selectable(selected, source, null, role = Role.Tab) { state.screen = screen },
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp, 32.dp).background(pill, CircleShape), Alignment.Center) {
            Glyph(screen.icon, tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant, size = 20.dp)
        }
        Text(
            screen.title, color = if (selected) colors.onSurface else colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun Header(state: AppState, titleBar: Dp) = Row(
    Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = if (titleBar > 0.dp) 14.dp else 8.dp, bottom = 8.dp).height(42.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (state.screen == Screen.NETWORK || state.screen == Screen.DATABASE) {
        AppPicker(state)
        Box(Modifier.weight(1f))
        IconAction(Icons.Refresh, "Look for devices and reconnect ($SHORTCUT_KEY R)") { state.refresh() }
    } else {
        if (state.screen == Screen.LICENSES) IconAction(Icons.Left, "Back to Settings (Esc)") { state.screen = Screen.SETTINGS }
        Title(if (state.screen == Screen.CONNECT) "Connect an app or a coding agent" else state.screen.title, Modifier.padding(start = 8.dp), size = 20.sp)
    }
}

@Composable
private fun AppPicker(state: AppState) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val names = state.snapshot.devices.associate { it.serial to it.displayName }
    val apps = state.snapshot.devices.flatMap { d -> d.apps.map { SessionKey(d.serial, it) } }
    val current = state.key
    val status = state.status
    val dot = when (status.state.takeIf { current != null }) {
        ConnectionState.CONNECTED -> LocalSignals.current.success
        ConnectionState.INCOMPATIBLE -> LocalSignals.current.serverError
        else -> colors.outline
    }
    val title = current?.processName ?: if (apps.isNotEmpty()) "Choose an app" else "No app connected"
    val details = when {
        current != null -> listOfNotNull(names[current.serial], (status.message ?: "Connecting…").takeIf { status.state != ConnectionState.CONNECTED || names[current.serial] == null })
            .joinToString("  ·  ")
        apps.isNotEmpty() -> if (apps.size == 1) "1 app available" else "${apps.size} apps available"
        else -> "Apps show up here when they run"
    }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(9.dp)).clickable(apps.isNotEmpty(), role = Role.DropdownList) { open = true }.padding(horizontal = 8.dp, vertical = 2.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(9.dp).background(dot, CircleShape))
            Column(Modifier.widthIn(max = 520.dp)) {
                Title(title)
                Text(details, color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (apps.isNotEmpty()) Glyph(Icons.Down)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(10.dp)) {
            apps.forEach { app ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        open = false
                        state.select(app)
                    }.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Label(app.processName, bold = app == current)
                    Hint(names[app.serial].orEmpty())
                }
            }
        }
    }
}

@Composable
private fun ApprovalRequest(state: AppState, device: DeviceState) = Row(
    Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth()
        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)).padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Glyph(Icons.Device, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    Text("${device.displayName} wants to send its network traffic to Peephole.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSecondaryContainer)
    Action("Not now") { state.ignored += device.serial }
    Action("Allow", primary = true) { state.approve(device.serial) }
}

@Composable
private fun Page(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp)) {
            Column(Modifier.widthIn(max = 720.dp), Arrangement.spacedBy(12.dp)) { content() }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
fun Panel(title: String, onClose: () -> Unit, content: @Composable () -> Unit) = Dialog(onDismissRequest = onClose) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.width(560.dp).heightIn(max = 620.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(18.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title(title, Modifier.weight(1f))
            IconAction(Icons.Close, "Close", onClick = onClose)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun ConnectHelp() {
    val commands = remember { agentCommand() }
    Group("Apps") {
        GroupRow("Android", "Add the Peephole library to your debug build and run it on an emulator or a device connected with adb. It then shows up by itself.")
        GroupRow("iOS", "Add the Peephole Swift package and call Peephole.start() first thing in the app. Simulators connect by themselves. Real devices also need your computer's address, and “Allow real devices” in Settings.")
        GroupRow("React Native and Expo", "Install react-native-peephole and import 'react-native-peephole/auto' first in the app's entry file. It works in Expo Go too. Phones on Wi-Fi also need “Allow real devices” in Settings.")
        GroupRow("Flutter", "Add the peephole_flutter package and call Peephole.start() first thing in main(). Real iPhones need the same as for iOS.")
    }
    Group("Coding agents") {
        GroupRow("Claude Code", "Agents can read the captured traffic and databases through Peephole's MCP server. Databases are read-only unless you add --allow-writes. For Claude Code, run:")
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            SelectionContainer(Modifier.weight(1f)) { Text(commands, style = smallMono) }
            Action("Copy", primary = true) { copyText(commands) }
        }
        GroupRow("Other clients", "Use the same program with the argument “mcp”, over standard input and output.")
    }
}

private fun agentCommand(): String {
    val program = System.getProperty("jpackage.app-path") ?: "/path/to/Peephole"
    return "claude mcp add peephole -- \"$program\" mcp"
}

@Composable
private fun Settings(state: AppState) {
    val colors = MaterialTheme.colorScheme
    val hub = remember { HubSettings() }
    var wifi by remember { mutableStateOf(hub.wifiEnabled) }
    var adb by remember { mutableStateOf(state.preferences.adbPath) }
    fun allowWifi(allowed: Boolean) {
        wifi = allowed
        hub.wifiEnabled = allowed
        state.refresh()
    }
    Group("Appearance") {
        GroupRow("Theme") {
            Box(Modifier.background(colors.surface, RoundedCornerShape(8.dp))) {
                Segments(ThemeChoice.entries.map { it.title }, state.theme.title) { title -> state.theme = ThemeChoice.entries.first { it.title == title } }
            }
        }
    }
    Group("Devices") {
        GroupRow(
            "Allow real devices on this network",
            "Simulators always can connect. Every new device must be allowed first. Traffic is sent unencrypted, so use a network you trust. Also applies to Android Studio and VS Code.",
            Modifier.toggleable(wifi, role = Role.Switch, onValueChange = ::allowWifi),
        ) { Switch(wifi, onCheckedChange = null) }
        GroupRow("Android SDK", "Path of adb or the SDK folder") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(adb, { adb = it }, "Found automatically", Modifier.width(300.dp))
                Action("Save", enabled = adb != state.preferences.adbPath, primary = true) {
                    state.preferences.adbPath = adb.trim()
                    adb = adb.trim()
                    state.refresh()
                }
            }
        }
    }
    Group("Keyboard shortcuts") {
        listOf(
            "Network, Database" to "$SHORTCUT_KEY 1, $SHORTCUT_KEY 2", "Settings" to "$SHORTCUT_KEY ,", "Filter calls" to "$SHORTCUT_KEY F",
            "Clear calls" to "$SHORTCUT_KEY K", "Previous, next call" to "↑, ↓", "Close details" to "Esc",
            "Refresh devices" to "$SHORTCUT_KEY R", "Run SQL" to "$SHORTCUT_KEY Enter",
        ).forEach { (name, keys) ->
            Row(Modifier.fillMaxWidth().background(colors.surfaceVariant).padding(horizontal = 20.dp, vertical = 9.dp)) {
                Label(name, Modifier.weight(1f))
                Label(keys, color = colors.primary, bold = true)
            }
        }
    }
    Group("About") {
        GroupRow("Version") { Title(TOOLS_VERSION) }
        GroupRow(
            "Open source licenses", "Peephole is MIT licensed, and made with Kotlin, Compose, Skia and others",
            Modifier.clickable(role = Role.Button) { state.screen = Screen.LICENSES },
        ) { Glyph(Icons.Right) }
    }
}
