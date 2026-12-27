package np.com.manjultamrakar.peephole.transport.hub

import np.com.manjultamrakar.peephole.engine.connection.AppLink
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.protocol.Json
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket

class HubTransport(
    private val settings: HubSettings = HubSettings(),
    private val port: Int = Hub.DEFAULT_PORT,
) : Transport {
    private val log = System.getLogger(HubTransport::class.java.name)
    private val lock = Any()
    private var hub: Hub? = null
    private var closed = false

    override fun poll(): DeviceSnapshot {
        val reply = try {
            runHub()
            ask("devices").use { Json.parseOrNull(it.getInputStream().bufferedReader().readLine().orEmpty()) as? Map<*, *> }
        } catch (e: IOException) {
            log.log(System.Logger.Level.DEBUG, "The hub on port $port is not usable", e)
            null
        }
        if (reply?.get("hub") == null) {
            return DeviceSnapshot(emptyList(), "Port $port is used by another program, so iOS and Expo apps can't connect.", available = false)
        }
        val apps = maps(reply["apps"]).groupBy { it["serial"].toString() }.map { (serial, apps) ->
            DeviceState(serial, apps.first()["device"].toString(), isOnline = true, apps = apps.map { it["process"].toString() }.sorted())
        }
        val pending = maps(reply["pending"]).map {
            DeviceState(
                serial = PENDING + it["id"],
                displayName = "${it["device"]} · ${it["process"]} (${it["address"]})",
                isOnline = false,
                apps = emptyList(),
                needsApproval = true,
            )
        }
        return DeviceSnapshot(apps + pending)
    }

    override fun open(serial: String, processName: String): AppLink {
        val socket = ask("open", mapOf("serial" to serial, "process" to processName))
        return object : AppLink {
            override val input: InputStream = socket.getInputStream()
            override val output: OutputStream = socket.getOutputStream()
            override fun close() = socket.close()
        }
    }

    override fun approve(serial: String) {
        ask("approve", mapOf("id" to serial.removePrefix(PENDING))).close()
    }

    override fun close() = synchronized(lock) {
        closed = true
        hub?.close()
        hub = null
    }

    private fun runHub(): Unit = synchronized(lock) {
        if (closed) return
        hub?.let {
            if (it.wifi == settings.wifiEnabled) return
            it.close()
            hub = null
        }
        try {
            connect().close()
        } catch (_: ConnectException) {
            hub = try {
                Hub(port, settings).also { it.start() }
            } catch (_: BindException) {
                null
            }
        }
    }

    private fun ask(command: String, argument: Map<String, Any?>? = null): Socket {
        val socket = connect()
        try {
            socket.getOutputStream().write((Hub.TOOL_PREFIX + command + argument?.let { " " + Json.stringify(it) }.orEmpty() + "\n").toByteArray())
            return socket
        } catch (e: IOException) {
            socket.close()
            throw e
        }
    }

    private fun connect(): Socket {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress("127.0.0.1", port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            return socket
        } catch (e: IOException) {
            socket.close()
            throw e
        }
    }

    private fun maps(value: Any?) = (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

    companion object {
        const val PORT = Hub.DEFAULT_PORT
        private const val PENDING = "pending:"
        private const val CONNECT_TIMEOUT_MS = 3_000

        private const val READ_TIMEOUT_MS = 20_000
    }
}
