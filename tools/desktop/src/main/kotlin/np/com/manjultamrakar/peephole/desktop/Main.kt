package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import np.com.manjultamrakar.peephole.desktop.resources.Res
import np.com.manjultamrakar.peephole.desktop.resources.peephole
import np.com.manjultamrakar.peephole.transport.adb.AdbLocator
import np.com.manjultamrakar.peephole.transport.adb.AdbTransport
import np.com.manjultamrakar.peephole.transport.hub.HubTransport
import org.jetbrains.compose.resources.painterResource

fun main(args: Array<String>) {
    if (args.firstOrNull() == "mcp") return np.com.manjultamrakar.peephole.mcp.main(args.drop(1).toTypedArray())
    System.setProperty("apple.awt.application.appearance", "system")
    val preferences = Preferences()
    val adb = AdbTransport("ADB not found. Install the Android SDK platform tools, or set the path in Settings.", HubTransport.PORT) { AdbLocator.find(preferences.adbPath) }
    application {
        val state = remember { AppState(listOf(adb, HubTransport()), preferences).also { it.start() } }
        val size = remember { preferences.windowSize.split('x').mapNotNull { it.toFloatOrNull()?.coerceIn(560f, 8000f) } }
        val windowState = rememberWindowState(size = if (size.size == 2) DpSize(size[0].dp, size[1].dp) else DpSize(1280.dp, 800.dp))
        Window(
            onCloseRequest = {
                if (windowState.placement == WindowPlacement.Floating) windowState.size.let { preferences.windowSize = "${it.width.value}x${it.height.value}" }
                state.close()
                exitApplication()
            },
            title = "Peephole",
            icon = painterResource(Res.drawable.peephole),
            state = windowState,
            onKeyEvent = { handleShortcut(state, it) },
        ) {
            remember {
                window.minimumSize = Dimension(1080, 600)
                if (isMac) {
                    for (name in listOf("fullWindowContent", "transparentTitleBar")) window.rootPane.putClientProperty("apple.awt.$name", true)
                    window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
                    MacWindow.watchSystemStrip(window)
                }
            }
            val dark = when (state.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            if (isWindows) LaunchedEffect(dark) { WindowsTitleBar.setDark(window, dark) }
            PeepholeTheme(dark) { MainWindow(state, if (isMac) 28.dp else 0.dp) { content -> if (isMac) MacTitleBar(content) else WindowDraggableArea { content() } } }
        }
    }
}
