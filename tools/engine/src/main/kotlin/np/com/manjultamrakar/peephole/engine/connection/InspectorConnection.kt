package np.com.manjultamrakar.peephole.engine.connection

import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.FEATURE_THROTTLING
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.lang.System.Logger.Level.DEBUG
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class ConnectionState { CONNECTING, CONNECTED, WAITING, INCOMPATIBLE, CLOSED }

internal class InspectorConnection(
    private val open: () -> AppLink,
    private val onEvent: (Envelope) -> Unit,
    private val onState: (ConnectionState, String?) -> Unit,
) {
    private val log = System.getLogger(InspectorConnection::class.java.name)
    private val threads = Executors.newCachedThreadPool(daemonThreads("Peephole connection"))

    @Volatile
    private var closed = false

    @Volatile
    private var link: AppLink? = null

    private val requestIds = AtomicLong()
    private val pending = ConcurrentHashMap<Long, CompletableFuture<DbResult>>()
    private val writeLock = Any()

    @Volatile
    var supportsDatabase = false
        private set

    @Volatile
    var supportsThrottling = false
        private set

    @Volatile
    private var throttle = Throttle.NONE

    fun throttle(throttle: Throttle) {
        this.throttle = throttle
        threads.execute {
            try {
                link?.takeIf { supportsThrottling }?.let { write(it) { ThrottleCodec.encode(this.throttle) } }
            } catch (e: IOException) {
                log.log(DEBUG, "Could not change the network speed", e)
            }
        }
    }

    fun request(request: DbRequest): CompletableFuture<DbResult> {
        val id = requestIds.incrementAndGet()
        val future = CompletableFuture<DbResult>()
        pending[id] = future
        future.completeOnTimeout(DbResult.Error("The app didn't answer within $REQUEST_TIMEOUT_SECONDS seconds"), REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        future.whenComplete { _, _ -> pending.remove(id) }
        threads.execute {
            try {
                write(link?.takeIf { supportsDatabase } ?: throw IOException("not connected")) { DbCodec.encodeRequest(id, request) }
            } catch (_: IOException) {
                future.complete(DbResult.Error("Not connected to the app"))
            }
        }
        return future
    }

    private fun write(link: AppLink, line: () -> String) = synchronized(writeLock) {
        link.output.write((line() + "\n").toByteArray())
        link.output.flush()
    }

    fun start() {
        threads.execute { runLoop() }
    }

    fun close() {
        closed = true
        try {
            link?.close()
        } catch (_: Exception) {
        }
    }

    private fun runLoop() {
        var backoffMs = 500L
        while (!closed) {
            onState(ConnectionState.CONNECTING, null)
            var gotHello = false
            try {
                open().use { l ->
                    link = l
                    val reader = BufferedReader(InputStreamReader(l.input, Charsets.UTF_8), 64 * 1024)
                    while (!closed) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) continue
                        val json = Json.parseOrNull(line) as? Map<*, *> ?: continue
                        val reply = DbCodec.decodeResult(json)
                        if (reply != null) {
                            pending[reply.first]?.complete(reply.second)
                            continue
                        }
                        val envelope = EventCodec.decodeMap(json) ?: continue
                        val event = envelope.event
                        if (event is InspectorEvent.Hello) {
                            if (event.protocolVersion != PROTOCOL_VERSION) {
                                onState(
                                    ConnectionState.INCOMPATIBLE,
                                    "App uses inspector protocol v${event.protocolVersion}, this tool supports v$PROTOCOL_VERSION. Update the library or the tool.",
                                )
                                closed = true
                                break
                            }
                            gotHello = true
                            supportsDatabase = FEATURE_DATABASE in event.features
                            supportsThrottling = FEATURE_THROTTLING in event.features
                            backoffMs = 500L
                            onState(ConnectionState.CONNECTED, "${event.appName ?: event.packageName} · pid ${event.pid}")
                        }
                        if (gotHello) onEvent(envelope)
                    }
                }
            } catch (e: SocketTimeoutException) {
                log.log(DEBUG, "Inspector connection timed out", e)
            } catch (e: Exception) {
                if (!closed) log.log(DEBUG, "Inspector connection failed", e)
            } finally {
                link = null
                supportsDatabase = false
                supportsThrottling = false
                pending.values.forEach { it.complete(DbResult.Error("The connection to the app was lost")) }
            }
            if (closed) break
            onState(ConnectionState.WAITING, if (gotHello) "Disconnected — waiting for the app…" else "Waiting for the app…")
            try {
                Thread.sleep(backoffMs)
            } catch (_: InterruptedException) {
                break
            }
            backoffMs = (backoffMs * 2).coerceAtMost(4_000)
        }
        onState(ConnectionState.CLOSED, null)
    }

    private companion object {
        const val REQUEST_TIMEOUT_SECONDS = 30L
    }
}
