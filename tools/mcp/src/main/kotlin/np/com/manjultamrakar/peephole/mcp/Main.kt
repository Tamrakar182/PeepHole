package np.com.manjultamrakar.peephole.mcp

import np.com.manjultamrakar.peephole.transport.adb.AdbLocator
import np.com.manjultamrakar.peephole.transport.adb.AdbTransport
import np.com.manjultamrakar.peephole.transport.hub.HubTransport
import kotlin.system.exitProcess

private const val USAGE = """Peephole MCP server. Talks to an MCP client over standard input and output.

Options:
  --allow-writes   also offer a tool that changes the app's databases
  --adb <path>     the adb executable or Android SDK to use (found automatically by default)
"""

fun main(args: Array<String>) {
    var allowWrites = false
    var adbPath: String? = null
    val rest = args.iterator()
    while (rest.hasNext()) {
        when (val arg = rest.next()) {
            "--allow-writes" -> allowWrites = true
            "--adb" -> adbPath = if (rest.hasNext()) rest.next() else fail("--adb needs a path")
            "--help", "-h" -> return println(USAGE)
            else -> fail("Unknown option $arg")
        }
    }
    val output = System.out
    System.setOut(System.err)
    AppInspector(listOf(AdbTransport(hubPort = HubTransport.PORT) { AdbLocator.find(adbPath) }, HubTransport())).use { inspector ->
        McpServer(Tools(inspector, allowWrites)).run(System.`in`, output)
    }
    exitProcess(0)
}

private fun fail(message: String): Nothing {
    System.err.println("$message\n\n$USAGE")
    exitProcess(2)
}
