package np.com.manjultamrakar.peephole.transport.adb

import np.com.manjultamrakar.peephole.protocol.SOCKET_PREFIX
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

data class AdbDevice(
    val serial: String,
    val state: String,
    val model: String?,
) {
    val isOnline: Boolean get() = state == "device"
}

data class DeviceDetails(val manufacturer: String?, val model: String?, val release: String?, val sdk: String?, val avdName: String?)

class AdbClient(val adb: File) {

    class Output(val exitCode: Int, val stdout: String, val stderr: String, val isTimeout: Boolean)

    fun run(vararg args: String, timeoutMs: Long = 5000): Output {
        val process = ProcessBuilder(listOf(adb.absolutePath) + args).start()
        process.outputStream.close()
        val stdout = collect(process.inputStream)
        val stderr = collect(process.errorStream)
        val finished = try {
            process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            throw e
        }
        if (!finished) {
            process.destroyForcibly()
            return Output(-1, "", "adb didn't answer within ${timeoutMs / 1000} seconds", isTimeout = true)
        }
        return Output(process.exitValue(), text(stdout), text(stderr), isTimeout = false)
    }

    private fun collect(stream: InputStream): CompletableFuture<String> {
        val result = CompletableFuture<String>()
        Thread({
            try {
                result.complete(stream.use { it.readBytes().decodeToString() })
            } catch (_: IOException) {
                result.complete("")
            }
        }, "Peephole adb output").apply { isDaemon = true }.start()
        return result
    }

    private fun text(output: CompletableFuture<String>): String = output.completeOnTimeout("", 2, TimeUnit.SECONDS).join()

    fun devices(): List<AdbDevice> {
        val out = run("devices", "-l")
        if (out.exitCode != 0 || out.isTimeout) throw IOException("adb devices failed: ${out.stderr.ifBlank { out.stdout }.trim()}")
        return parseDevices(out.stdout)
    }

    fun details(serial: String): DeviceDetails {
        val props = listOf("ro.product.manufacturer", "ro.product.model", "ro.build.version.release", "ro.build.version.sdk", "ro.boot.qemu.avd_name", "ro.kernel.qemu.avd_name")
        val out = run("-s", serial, "shell", props.joinToString("; ") { "getprop $it" })
        val lines = out.stdout.lines().map { it.trim() }
        fun at(i: Int) = lines.getOrNull(i)?.takeIf { it.isNotEmpty() }
        return DeviceDetails(at(0), at(1), at(2), at(3), at(4) ?: at(5))
    }

    fun inspectableProcesses(serial: String): List<String> {
        val out = run("-s", serial, "shell", "cat", "/proc/net/unix")
        if (out.exitCode != 0 || out.isTimeout) return emptyList()
        return parseInspectorSockets(out.stdout)
    }

    fun forward(serial: String, socketName: String): Int {
        val out = run("-s", serial, "forward", "tcp:0", "localabstract:$socketName")
        val port = out.stdout.trim().lines().lastOrNull()?.trim()?.toIntOrNull()
        if (out.exitCode != 0 || port == null) throw IOException("adb forward failed: ${out.stderr.ifBlank { out.stdout }.trim()}")
        return port
    }

    fun removeForward(serial: String, port: Int) {
        try {
            run("-s", serial, "forward", "--remove", "tcp:$port", timeoutMs = 3000)
        } catch (_: Exception) {
        }
    }

    fun reversedPorts(serial: String): Set<Int> = run("-s", serial, "reverse", "--list").let { if (it.exitCode == 0) parseReversed(it.stdout) else emptySet() }

    fun reverse(serial: String, port: Int): Boolean = run("-s", serial, "reverse", "tcp:$port", "tcp:$port").exitCode == 0

    fun removeReverse(serial: String, port: Int) {
        run("-s", serial, "reverse", "--remove", "tcp:$port", timeoutMs = 3000)
    }

    companion object {
        fun parseReversed(output: String): Set<Int> = output.lineSequence()
            .mapNotNull { line -> line.trim().split(Regex("\\s+")).getOrNull(1)?.takeIf { it.startsWith("tcp:") }?.removePrefix("tcp:")?.toIntOrNull() }
            .toSet()

        fun parseDevices(output: String): List<AdbDevice> = output.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("List of devices") && !it.startsWith("*") }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 2) return@mapNotNull null
                val model = parts.drop(2).firstOrNull { it.startsWith("model:") }?.removePrefix("model:")
                AdbDevice(parts[0], parts[1], model)
            }
            .toList()

        fun parseInspectorSockets(procNetUnix: String): List<String> = procNetUnix.lineSequence()
            .mapNotNull { line ->
                val path = line.trim().substringAfterLast(' ', "")
                if (path.startsWith("@$SOCKET_PREFIX")) path.removePrefix("@$SOCKET_PREFIX") else null
            }
            .distinct()
            .sorted()
            .toList()
    }
}
