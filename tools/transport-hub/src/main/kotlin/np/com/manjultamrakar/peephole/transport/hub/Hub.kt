package np.com.manjultamrakar.peephole.transport.hub

import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Json
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class Hub(port: Int, private val settings: HubSettings) : Closeable {
    private class Pending(val name: String, val app: String, val address: String, val key: String?) {
        val decided = CountDownLatch(1)

        @Volatile
        var approved = false
    }

    val wifi = settings.wifiEnabled
    private val server = ServerSocket().apply {
        reuseAddress = !System.getProperty("os.name").orEmpty().startsWith("Windows")
        try {
            bind(if (wifi) InetSocketAddress(port) else InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
        } catch (e: IOException) {
            close()
            throw e
        }
    }
    private val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private val apps = ConcurrentHashMap<Pair<String, String>, HubApp>()
    private val pending = ConcurrentHashMap<String, Pending>()

    private val approvedWithoutKey: MutableSet<Pair<String, String>> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var acceptor: Thread? = null

    fun start() {
        acceptor = thread("Peephole hub") { accept() }
    }

    private fun accept() {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                continue
            }
            sockets += socket
            thread("Peephole hub client") {
                try {
                    socket.use { serve(it) }
                } catch (_: IOException) {
                } finally {
                    sockets -= socket
                }
            }
        }
    }

    override fun close() {
        server.close()
        acceptor?.join(CLOSE_TIMEOUT_MS)
        pending.values.forEach { it.decided.countDown() }
        sockets.forEach { it.close() }
    }

    private fun serve(socket: Socket) {
        socket.tcpNoDelay = true
        socket.soTimeout = TIMEOUT_MS
        val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
        val first = readLine(input) ?: return
        when {
            first.startsWith("GET /app ") -> serveApp(socket, input)
            first.startsWith(TOOL_PREFIX) && socket.inetAddress.isLoopbackAddress -> {
                val (command, argument) = first.removePrefix(TOOL_PREFIX).split(' ', limit = 2).let { it[0] to it.getOrNull(1) }
                serveTool(socket, input, command, argument?.let { Json.parseOrNull(it) as? Map<*, *> }.orEmpty())
            }
            else -> socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        }
    }

    private fun serveApp(socket: Socket, input: InputStream) {
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (headers.size > 100) return
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
        }
        val key = headers["sec-websocket-key"]
        if (key == null || !isFromApp(headers["host"], headers["origin"])) {
            socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val peer = WebSocketPeer(input, socket.getOutputStream())
        peer.accept(key)
        val hello = peer.read()?.let(EventCodec::decode)?.event as? InspectorEvent.Hello ?: return
        val address = socket.inetAddress.hostAddress
        val name = hello.device?.name ?: hello.appName ?: address
        if (!socket.inetAddress.isLoopbackAddress && !awaitApproval(socket, Pending(name, hello.processName, address, hello.device?.key))) return

        val outbox = Outbox("Peephole hub to app", { if (it == null) peer.ping() else peer.send(it) }, socket::close)
        val app = HubApp(
            serial = hello.device?.id ?: address,
            deviceName = name,
            processName = hello.processName,
            hello = EventCodec.encode(Envelope(0, hello.copy(device = hello.device?.copy(key = null)))),
            sendToApp = outbox::send,
            disconnect = socket::close,
        )
        val id = app.serial to app.processName
        apps.put(id, app)?.disconnect()
        outbox.start()
        try {
            while (true) app.onAppLine(peer.read() ?: break)
        } finally {
            apps.remove(id, app)
            outbox.close()
            app.closeTools()
        }
    }

    private fun isFromApp(host: String?, origin: String?): Boolean {
        val target = hostOf(host ?: return false)
        val local = target == "localhost" || target.endsWith(".local") || target.startsWith("[") || target.matches(IPV4)
        return local && (origin == null || hostOf(origin.substringAfter("://")) == target)
    }

    private fun hostOf(authority: String): String =
        (if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore('/').substringBefore(':')).lowercase()

    private fun awaitApproval(socket: Socket, request: Pending): Boolean {
        val known = if (request.key != null) settings.isApproved(request.key) else (request.address to request.app) in approvedWithoutKey
        if (known) return true
        if (pending.size >= MAX_PENDING) return false
        val id = UUID.randomUUID().toString()
        pending.values.filter { it.address == request.address && it.app == request.app }.forEach { it.decided.countDown() }
        pending[id] = request
        try {
            while (!request.decided.await(1, TimeUnit.SECONDS)) if (socket.isClosed) return false
        } finally {
            pending.remove(id)
        }
        if (request.approved) {
            if (request.key != null) settings.approve(request.key) else approvedWithoutKey += request.address to request.app
        }
        return request.approved
    }

    private fun serveTool(socket: Socket, input: InputStream, command: String, argument: Map<*, *>) {
        when (command) {
            "devices" -> {
                val reply = mapOf(
                    "hub" to 1,
                    "apps" to apps.values.map { mapOf("serial" to it.serial, "device" to it.deviceName, "process" to it.processName) },
                    "pending" to pending.map { (id, p) -> mapOf("id" to id, "device" to p.name, "process" to p.app, "address" to p.address) },
                )
                socket.getOutputStream().write((Json.stringify(reply) + "\n").toByteArray())
            }
            "approve" -> pending[argument["id"]]?.let {
                it.approved = true
                it.decided.countDown()
            }
            "open" -> apps[argument["serial"].toString() to argument["process"].toString()]?.let { serveSession(socket, input, it) }
        }
    }

    private fun serveSession(socket: Socket, input: InputStream, app: HubApp) {
        socket.soTimeout = 0
        val output = socket.getOutputStream().buffered(64 * 1024)
        val outbox = Outbox("Peephole hub to tool", {
            output.write((it.orEmpty() + "\n").toByteArray())
            output.flush()
        }, socket::close)
        app.attach(outbox, socket::close)
        outbox.start()
        try {
            val reader = input.bufferedReader()
            while (true) app.onToolLine(outbox, reader.readLine() ?: break)
        } finally {
            app.detach(outbox)
            outbox.close()
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (line.length < MAX_LINE) {
            when (val c = input.read()) {
                -1 -> return null
                '\n'.code -> return line.toString().removeSuffix("\r")
                else -> line.append(c.toChar())
            }
        }
        return null
    }

    private fun thread(name: String, block: () -> Unit) = Thread(block, name).apply {
        isDaemon = true
        start()
    }

    companion object {
        const val DEFAULT_PORT = 47800
        const val TOOL_PREFIX = "PEEPHOLE "

        private const val TIMEOUT_MS = 20_000
        private const val CLOSE_TIMEOUT_MS = 1_000L
        private const val MAX_PENDING = 10
        private const val MAX_LINE = 8 * 1024
        private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")
    }
}
