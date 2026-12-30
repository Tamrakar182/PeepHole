package np.com.manjultamrakar.peephole.mcp

import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.engine.model.Session
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.StoreChanges
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

internal class ToolException(message: String) : Exception(message)

internal class AppInspector(transports: List<Transport>, private val warmUpMs: Long = 6_000) : AutoCloseable {
    private val loop = Executors.newSingleThreadScheduledExecutor { Thread(it, "Peephole inspector").apply { isDaemon = true } }
    private val client = InspectorClient(transports, mainThread = {
        try {
            loop.execute(it)
        } catch (_: RejectedExecutionException) {
        }
    })
    private val started = System.nanoTime()

    private val known = LinkedHashSet<SessionKey>()

    @Volatile
    private var lastChange = System.nanoTime()

    init {
        client.addListener(object : InspectorClient.Listener {
            override fun entriesChanged(changes: StoreChanges) {
                lastChange = System.nanoTime()
            }
            override fun connectionChanged(status: ConnectionStatus) {
                lastChange = System.nanoTime()
                if (status.state == ConnectionState.CONNECTED) status.key?.let(known::add)
            }
        })
        loop.scheduleWithFixedDelay(client::drain, 0, 50, TimeUnit.MILLISECONDS)
        client.start()
    }

    fun <T> on(block: InspectorClient.() -> T): T = try {
        loop.submit(Callable { client.block() }).get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    fun waitUntil(timeoutMs: Long, condition: InspectorClient.() -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (!on(condition)) {
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(50)
        }
        return true
    }

    fun warmUp(enough: InspectorClient.() -> Boolean = { false }) {
        val left = warmUpMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        if (left > 0) waitUntil(left, enough)
    }

    fun seenIds(): Set<String> = on { known.flatMapTo(HashSet()) { key -> store.session(key).entries.map { it.id } } }

    fun knownApps(): List<SessionKey> = on { known.toList() }

    fun <T> session(app: String?, block: InspectorClient.(Session) -> T): T {
        val key = connect(app)
        return on { block(store.session(key)) }
    }

    fun connect(app: String?): SessionKey {
        warmUp { app != null && find(app).isNotEmpty() }
        val (key, live) = on {
            val matches = find(app)
            val key = matches.singleOrNull() ?: throw ToolException(explain(app, matches))
            key to (key in liveApps())
        }
        if (!live) return key
        on { select(key) }
        val connected = waitUntil(CONNECT_TIMEOUT_MS) { status.key == key && status.state in setOf(ConnectionState.CONNECTED, ConnectionState.INCOMPATIBLE) }
        val status = on { this.status }
        if (status.state == ConnectionState.INCOMPATIBLE) throw ToolException(status.message ?: "Incompatible app")
        if (!connected && key !in knownApps()) throw ToolException("${key.processName} was found but didn't answer. Is it still running?")
        waitUntil(SETTLE_TIMEOUT_MS) { System.nanoTime() - lastChange > SETTLE_NS }
        return key
    }

    fun request(app: String?, request: DbRequest): DbResult {
        val key = connect(app)
        val result = CompletableFuture<DbResult>()
        on {
            if (currentKey != key) throw ToolException("${key.processName} isn't running")
            if (!supportsDatabase) throw ToolException("${key.processName} doesn't offer its databases. That needs an Android app with version 0.2.0 or newer of the Peephole library.")
            request(request) { result.complete(it) }
        }
        val reply = result.completeOnTimeout(DbResult.Error("The app didn't answer"), REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).get()
        if (reply is DbResult.Error) throw ToolException(reply.message)
        return reply
    }

    private fun InspectorClient.liveApps() = snapshot.devices.flatMap { d -> d.apps.map { SessionKey(d.serial, it) } }

    private fun InspectorClient.find(app: String?): List<SessionKey> {
        fun fits(key: SessionKey) = app == null || app == key.processName || app == "${key.serial}/${key.processName}"
        return liveApps().filter(::fits).ifEmpty { known.filter(::fits) }
    }

    private fun InspectorClient.explain(app: String?, matches: List<SessionKey>): String {
        if (matches.isNotEmpty()) {
            return "Several apps are running. Pass one of these as \"app\": " + matches.joinToString { "${it.serial}/${it.processName}" }
        }
        val live = liveApps()
        return when {
            app != null && live.isNotEmpty() -> "No app \"$app\". Running: " + live.joinToString { "${it.serial}/${it.processName}" }
            else -> "No inspectable app is running. It must be a debug build with the Peephole library, on a connected device, emulator or simulator." +
                snapshot.error?.let { " $it" }.orEmpty() + if (snapshot.devices.any { it.needsApproval }) " $NEEDS_APPROVAL" else ""
        }
    }

    override fun close() {
        try {
            on { close() }
        } catch (_: RejectedExecutionException) {
        }
        loop.shutdown()
    }

    companion object {
        const val NEEDS_APPROVAL = "A device waits for permission: ask the user to allow it in the Peephole desktop app, Android Studio or VS Code."
        private const val CONNECT_TIMEOUT_MS = 8_000L
        private const val SETTLE_TIMEOUT_MS = 5_000L
        private const val SETTLE_NS = 300_000_000L
        private const val REQUEST_TIMEOUT_SECONDS = 35L
    }
}
