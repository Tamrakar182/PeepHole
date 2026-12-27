package np.com.manjultamrakar.peephole.transport.adb

import np.com.manjultamrakar.peephole.engine.connection.AppLink
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.protocol.SOCKET_PREFIX
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class AdbTransport(
    private val notFoundMessage: String = "ADB not found. Install the Android SDK platform tools, or set ANDROID_HOME.",
    private val hubPort: Int? = null,
    private val locate: () -> File?,
) : Transport {
    private val log = System.getLogger(AdbTransport::class.java.name)
    private val detailsCache = ConcurrentHashMap<String, DeviceDetails>()
    private val reversed = HashSet<String>()

    override fun poll(): DeviceSnapshot {
        val adb = AdbClient(locate() ?: return DeviceSnapshot(emptyList(), notFoundMessage, available = false))
        return try {
            val devices = adb.devices()
            devices.filter { it.isOnline }.forEach { offerHub(adb, it.serial) }
            DeviceSnapshot(devices.map { state(adb, it) })
        } catch (e: Exception) {
            log.log(System.Logger.Level.DEBUG, "adb poll failed", e)
            DeviceSnapshot(emptyList(), e.message ?: e.toString())
        }
    }

    private fun offerHub(adb: AdbClient, serial: String) {
        val port = hubPort ?: return
        val ports = adb.reversedPorts(serial)
        if (ports.isNotEmpty() && port !in ports && adb.reverse(serial, port)) reversed += serial
    }

    override fun close() {
        val adb = AdbClient(locate() ?: return)
        reversed.forEach { serial ->
            try {
                adb.removeReverse(serial, hubPort ?: return)
            } catch (_: IOException) {
            }
        }
        reversed.clear()
    }

    override fun open(serial: String, processName: String): AppLink {
        val adb = AdbClient(locate() ?: throw IOException(notFoundMessage))
        val port = adb.forward(serial, SOCKET_PREFIX + processName)
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress("127.0.0.1", port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            return ForwardedLink(socket) { adb.removeForward(serial, port) }
        } catch (e: IOException) {
            socket.close()
            adb.removeForward(serial, port)
            throw e
        }
    }

    private fun state(adb: AdbClient, device: AdbDevice): DeviceState {
        val details = detailsCache[device.serial]
            ?: device.takeIf { it.isOnline }?.let { runCatching { adb.details(it.serial) }.getOrNull() }
                ?.also { detailsCache[device.serial] = it }
        return DeviceState(
            serial = device.serial,
            displayName = displayName(device, details),
            isOnline = device.isOnline,
            apps = if (device.isOnline) runCatching { adb.inspectableProcesses(device.serial) }.getOrDefault(emptyList()) else emptyList(),
        )
    }

    private class ForwardedLink(private val socket: Socket, private val removeForward: () -> Unit) : AppLink {
        private val closed = AtomicBoolean()
        override val input: InputStream = socket.getInputStream()
        override val output: OutputStream = socket.getOutputStream()

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            socket.close()
            Thread(removeForward, "Peephole remove forward").apply { isDaemon = true }.start()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 3_000

        private const val READ_TIMEOUT_MS = 20_000

        internal fun displayName(device: AdbDevice, details: DeviceDetails?): String {
            val name = when {
                details?.avdName != null -> details.avdName.replace('_', ' ')
                details?.model != null -> listOfNotNull(details.manufacturer?.replaceFirstChar { it.uppercase() }, details.model)
                    .distinct().joinToString(" ")
                device.model != null -> device.model.replace('_', ' ')
                else -> device.serial
            }
            return name + (details?.release?.let { " · Android $it" } ?: "")
        }
    }
}
