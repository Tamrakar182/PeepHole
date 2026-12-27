package np.com.manjultamrakar.peephole.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import np.com.manjultamrakar.peephole.desktop.resources.Res
import np.com.manjultamrakar.peephole.desktop.resources.peephole
import np.com.manjultamrakar.peephole.transport.adb.AdbLocator
import np.com.manjultamrakar.peephole.transport.adb.AdbTransport
import np.com.manjultamrakar.peephole.transport.hub.HubTransport
import java.awt.Dimension
import org.jetbrains.compose.resources.painterResource

fun main(args: Array<String>) {
    if (args.firstOrNull() == "mcp") return np.com.manjultamrakar.peephole.mcp.main(args.drop(1).toTypedArray())
    System.setProperty("apple.awt.application.appearance", "system")
    val preferences = Preferences()
    val adb = AdbTransport("ADB not found. Install the Android SDK platform tools, or set the path in Settings.", HubTransport.PORT) { AdbLocator.find(preferences.adbPath) }
    application {
        val state = remember { AppState(listOf(adb, HubTransport()), preferences).also { it.start() } }
        Window(
            onCloseRequest = {
                state.close()
                exitApplication()
            },
            title = "Peephole",
            icon = painterResource(Res.drawable.peephole),
            state = rememberWindowState(size = DpSize(1280.dp, 800.dp)),
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(960, 560) }
            PeepholeTheme { MainWindow(state) }
        }
    }
}
