package np.com.manjultamrakar.peephole.bridge

import np.com.manjultamrakar.peephole.transport.adb.AdbLocator
import np.com.manjultamrakar.peephole.transport.adb.AdbTransport
import np.com.manjultamrakar.peephole.transport.hub.HubSettings
import np.com.manjultamrakar.peephole.transport.hub.HubTransport
import kotlin.system.exitProcess

private const val ADB_NOT_FOUND = "ADB not found. Install the Android SDK platform tools, or set peephole.adbPath in the settings."

fun main(args: Array<String>) {
    val adbPath = args.toList().zipWithNext().firstOrNull { it.first == "--adb" }?.second
    val output = System.out
    System.setOut(System.err)
    val settings = HubSettings()
    val adb = AdbTransport(ADB_NOT_FOUND, HubTransport.PORT) { AdbLocator.find(adbPath) }
    Bridge(listOf(adb, HubTransport(settings)), settings, output).use { it.run(System.`in`) }
    exitProcess(0)
}
