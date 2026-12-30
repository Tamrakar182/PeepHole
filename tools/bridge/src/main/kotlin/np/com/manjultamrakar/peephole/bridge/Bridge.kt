package np.com.manjultamrakar.peephole.bridge

import np.com.manjultamrakar.peephole.engine.TOOLS_VERSION
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.engine.export.CurlExporter
import np.com.manjultamrakar.peephole.engine.export.HarExporter
import np.com.manjultamrakar.peephole.engine.export.HttpTextExporter
import np.com.manjultamrakar.peephole.engine.export.WsTextExporter
import np.com.manjultamrakar.peephole.engine.model.EntryFilter
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.StatusFilter
import np.com.manjultamrakar.peephole.engine.model.StoreChanges
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.transport.hub.HubSettings
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

internal class Bridge(
    transports: List<Transport>,
    private val settings: HubSettings,
    private val output: OutputStream,
) : AutoCloseable {
    private val loop = Executors.newSingleThreadScheduledExecutor { Thread(it, "Peephole bridge").apply { isDaemon = true } }
    private val client = InspectorClient(transports, ::onLoop)
    private val databases = Databases(client)
    private var filter = EntryFilter()
    private val shown = HashSet<String>()

    init {
        client.addListener(object : InspectorClient.Listener {
            override fun devicesChanged(snapshot: DeviceSnapshot) {
                sendDevices()
                if (client.currentKey == null) snapshot.devices.firstNotNullOfOrNull { d -> d.apps.firstOrNull()?.let { SessionKey(d.serial, it) } }?.let(::select)
            }
            override fun connectionChanged(status: ConnectionStatus) = sendStatus()
            override fun entriesChanged(changes: StoreChanges) = sendChanges(changes)
        })
    }

    fun run(input: InputStream) {
        onLoop {
            sendDevices()
            sendStatus()
            client.start()
        }
        loop.scheduleWithFixedDelay(client::drain, 0, DRAIN_MS, TimeUnit.MILLISECONDS)
        input.bufferedReader().forEachLine { line ->
            val message = Json.parseOrNull(line) as? Map<*, *> ?: return@forEachLine
            onLoop { receive(message) }
        }
    }

    private fun onLoop(block: Runnable) {
        try {
            loop.execute(block)
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun receive(message: Map<*, *>) {
        val id = message["id"]
        val reply = object : Reply {
            override fun result(value: Any?) = send(mapOf("id" to id, "result" to value))
            override fun error(message: String) = send(mapOf("id" to id, "error" to message))
        }
        try {
            val params = Params(message["params"] as? Map<*, *> ?: emptyMap<Any, Any>())
            if (!databases.handle(message["method"], params, reply)) reply.result(handle(message["method"], params))
        } catch (e: Exception) {
            reply.error(e.message ?: e.toString())
        }
    }

    private fun handle(method: Any?, params: Params): Any? = when (method) {
        "select" -> select(SessionKey(params.text("serial"), params.text("process")))
        "approve" -> client.approve(params.text("serial"))
        "refresh" -> {
            client.refreshDevices()
            client.reconnect()
            sendStatus()
        }
        "clear" -> client.currentKey?.let(client::clear)
        "pause" -> client.store.recording = !params.flag("paused")
        "filter" -> {
            filter = EntryFilter(
                params.text("query"),
                params.texts("kinds").map(EntryKind::valueOf).toSet(),
                StatusFilter.valueOf(params.text("status")),
            )
            sendAll()
        }
        "details" -> entry(params).let(Render::details)
        "messages" -> Render.messages(socket(params), params.number("from"))
        "message" -> Render.message(socket(params), params.number("index"))
        "copyMessages" -> copyMessages(socket(params), params.numbersOrNull("indexes"))
        "speed" -> {
            client.speed = NetworkSpeed.valueOf(params.text("speed"))
            sendStatus()
        }
        "copy" -> copy(entry(params), params.text("what"))
        "har" -> HarExporter.toHar(entries().filter(filter::matches).filterIsInstance<HttpEntry>(), TOOLS_VERSION)
        "wifi" -> {
            params.flagOrNull("enabled")?.let {
                settings.wifiEnabled = it
                client.refreshDevices()
            }
            settings.wifiEnabled
        }
        else -> throw IllegalArgumentException("Unknown method $method")
    }.takeIf { it != Unit }

    private fun select(key: SessionKey) {
        databases.forget()
        client.select(key)
        sendAll()
    }

    private fun entries(): List<NetworkEntry> = client.currentKey?.let { client.store.session(it).entries }.orEmpty()

    private fun entry(params: Params): NetworkEntry {
        val id = params.text("id")
        return entries().firstOrNull { it.id == id } ?: throw IllegalArgumentException("This call is no longer kept")
    }

    private fun socket(params: Params) = entry(params) as? WsEntry ?: throw IllegalArgumentException("Not a WebSocket")

    private fun copy(entry: NetworkEntry, what: String): String {
        val http = entry as? HttpEntry
        return when (what) {
            "url" -> entry.url
            "curl" -> http?.request?.let(CurlExporter::toCurl)
            "request" -> http?.request?.let(HttpTextExporter::request)
            "response" -> http?.response?.let(HttpTextExporter::response)
            else -> null
        } ?: throw IllegalArgumentException("There is no $what to copy")
    }

    private fun copyMessages(socket: WsEntry, indexes: Set<Int>?): String {
        val messages = socket.messages.filterIndexed { i, _ -> indexes == null || i + socket.droppedMessages in indexes }
        require(messages.isNotEmpty()) { "These messages are no longer kept" }
        return WsTextExporter.messages(messages)
    }

    private fun sendDevices() {
        val snapshot = client.snapshot
        event(
            "devices",
            "available" to snapshot.available,
            "error" to snapshot.error,
            "devices" to snapshot.devices.map {
                mapOf("serial" to it.serial, "name" to it.displayName, "apps" to it.apps, "needsApproval" to it.needsApproval)
            },
        )
    }

    private fun sendStatus() {
        val status = client.status
        event(
            "status",
            "serial" to status.key?.serial,
            "process" to status.key?.processName,
            "state" to status.state.name,
            "message" to status.message,
            "database" to client.supportsDatabase,
            "throttling" to client.supportsThrottling,
            "speed" to client.speed.name,
            "speeds" to NetworkSpeed.entries.map { mapOf("value" to it.name, "text" to listOf(it.label, it.details).filter(String::isNotEmpty).joinToString(" · ")) },
        )
    }

    private fun sendAll() {
        val matches = entries().filter(filter::matches)
        shown.clear()
        matches.mapTo(shown) { it.id }
        sendEntries(reset = true, matches, emptyList())
    }

    private fun sendChanges(changes: StoreChanges) {
        val key = client.currentKey ?: return
        if (key in changes.reset) return sendAll()
        val entries = entries()
        val updated = changes.updated[key].orEmpty()
        val firstNew = entries.size - (changes.appended[key] ?: 0)
        val changed = entries.filterIndexed { i, e -> i >= firstNew || e.id in updated }
        if (changed.isEmpty()) return
        val (matching, others) = changed.partition(filter::matches)
        matching.mapTo(shown) { it.id }
        sendEntries(reset = false, matching, others.map { it.id }.filter(shown::remove))
    }

    private fun sendEntries(reset: Boolean, entries: List<NetworkEntry>, removed: List<String>) =
        event("entries", "reset" to reset, "entries" to entries.map(Render::summary), "removed" to removed, "total" to entries().size)

    private fun event(name: String, vararg values: Pair<String, Any?>) = send(mapOf("event" to name, *values))

    private fun send(message: Map<String, Any?>) = synchronized(output) {
        output.write((Json.stringify(message) + "\n").toByteArray())
        output.flush()
    }

    override fun close() {
        onLoop(client::close)
        loop.shutdown()
        loop.awaitTermination(2, TimeUnit.SECONDS)
    }

    private companion object {
        const val DRAIN_MS = 150L
    }
}

internal interface Reply {
    fun result(value: Any?)
    fun error(message: String)
}

internal class Params(private val values: Map<*, *>) {
    fun text(name: String): String = textOrNull(name) ?: missing(name)
    fun textOrNull(name: String): String? = values[name] as? String
    fun texts(name: String): List<String> = (values[name] as? List<*>)?.filterIsInstance<String>() ?: missing(name)
    fun numbersOrNull(name: String): Set<Int>? = (values[name] as? List<*>)?.filterIsInstance<Number>()?.mapTo(HashSet()) { it.toInt() }
    fun number(name: String): Int = (values[name] as? Number)?.toInt() ?: missing(name)
    fun flag(name: String): Boolean = flagOrNull(name) ?: missing(name)
    fun flagOrNull(name: String): Boolean? = values[name] as? Boolean

    private fun missing(name: String): Nothing = throw IllegalArgumentException("Missing \"$name\"")
}
