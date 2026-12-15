package np.com.manjultamrakar.peephole.ide.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import np.com.manjultamrakar.peephole.ide.adb.AdbClient
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class ConnectionState { CONNECTING, CONNECTED, WAITING, INCOMPATIBLE, CLOSED }

/**
 * Connects to one app's inspector socket through `adb forward`, streams its events and sends it requests.
 * Reconnects automatically (e.g. when the app restarts) until [close] is called.
 */
class InspectorConnection(
    private val adb: AdbClient,
    private val serial: String,
    private val socketName: String,
    private val onEvent: (Envelope) -> Unit,
    private val onState: (ConnectionState, String?) -> Unit,
) {
    private val log = logger<InspectorConnection>()

    @Volatile
    private var closed = false

    @Volatile
    private var socket: Socket? = null

    private val requestIds = AtomicLong()
    private val pending = ConcurrentHashMap<Long, CompletableFuture<DbResult>>()
    private val writeLock = Any()

    /** True while connected to an app whose library answers database requests. */
    @Volatile
    var supportsDatabase = false
        private set

    /** Never completes exceptionally: problems are reported as [DbResult.Error]. */
    fun request(request: DbRequest): CompletableFuture<DbResult> {
        val id = requestIds.incrementAndGet()
        val future = CompletableFuture<DbResult>()
        pending[id] = future
        future.completeOnTimeout(DbResult.Error("The app didn't answer within $REQUEST_TIMEOUT_SECONDS seconds"), REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        future.whenComplete { _, _ -> pending.remove(id) }
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val out = socket?.takeIf { supportsDatabase }?.getOutputStream() ?: throw java.io.IOException("not connected")
                val line = (DbCodec.encodeRequest(id, request) + "\n").toByteArray()
                synchronized(writeLock) {
                    out.write(line)
                    out.flush()
                }
            } catch (_: java.io.IOException) {
                future.complete(DbResult.Error("Not connected to the app"))
            }
        }
        return future
    }

    fun start() {
        ApplicationManager.getApplication().executeOnPooledThread { runLoop() }
    }

    fun close() {
        closed = true
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun runLoop() {
        var backoffMs = 500L
        while (!closed) {
            onState(ConnectionState.CONNECTING, null)
            var port = -1
            var gotHello = false
            try {
                port = adb.forward(serial, socketName)
                Socket().use { s ->
                    socket = s
                    s.connect(InetSocketAddress("127.0.0.1", port), 3000)
                    s.soTimeout = 20_000 // the app sends a heartbeat every 5s
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8), 64 * 1024)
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
                                    "App uses inspector protocol v${event.protocolVersion}, plugin supports v$PROTOCOL_VERSION. Update the library or the plugin.",
                                )
                                closed = true
                                break
                            }
                            gotHello = true
                            supportsDatabase = FEATURE_DATABASE in event.features
                            backoffMs = 500L
                            onState(ConnectionState.CONNECTED, "${event.appName ?: event.packageName} · pid ${event.pid}")
                        }
                        if (gotHello) onEvent(envelope)
                    }
                }
            } catch (e: SocketTimeoutException) {
                log.debug("Inspector connection timed out", e)
            } catch (e: Exception) {
                if (!closed) log.debug("Inspector connection failed", e)
            } finally {
                socket = null
                supportsDatabase = false
                pending.values.forEach { it.complete(DbResult.Error("The connection to the app was lost")) }
                if (port > 0) adb.removeForward(serial, port)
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
