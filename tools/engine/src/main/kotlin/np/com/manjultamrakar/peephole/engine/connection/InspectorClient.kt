package np.com.manjultamrakar.peephole.engine.connection

import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.SessionStore
import np.com.manjultamrakar.peephole.engine.model.StoreChanges
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

data class ConnectionStatus(val key: SessionKey?, val state: ConnectionState, val message: String?)

class InspectorClient(
    transports: List<Transport>,
    private val mainThread: Executor,
    maxEntries: () -> Int = { 2000 },
) : AutoCloseable {

    interface Listener {
        fun devicesChanged(snapshot: DeviceSnapshot) {}
        fun connectionChanged(status: ConnectionStatus) {}
        fun entriesChanged(changes: StoreChanges) {}
    }

    val store = SessionStore(maxEntries)

    var snapshot = DeviceSnapshot(emptyList(), available = false)
        private set
    var status = ConnectionStatus(null, ConnectionState.CLOSED, null)
        private set
    var currentKey: SessionKey? = null
        private set

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val incoming = ConcurrentLinkedQueue<Pair<SessionKey, Envelope>>()
    private var connection: InspectorConnection? = null
    private val monitor = DeviceMonitor(transports) { snap -> mainThread.execute { updateSnapshot(snap) } }

    fun start() = monitor.start()

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun setPollingFast(fast: Boolean) {
        monitor.fast = fast
    }

    fun refreshDevices() = monitor.refreshNow()

    fun approve(serial: String) = monitor.approve(serial)

    fun select(key: SessionKey?) {
        if (key == currentKey) return
        connection?.close()
        connection = null
        currentKey = key
        speed = NetworkSpeed.FULL
        updateStatus(ConnectionStatus(key, if (key == null) ConnectionState.CLOSED else ConnectionState.CONNECTING, null))
        if (key == null || !snapshot.available) return
        val conn = InspectorConnection(
            open = { monitor.transportOf(key.serial).open(key.serial, key.processName) },
            onEvent = { incoming.add(key to it) },
            onState = { state, message ->
                mainThread.execute {
                    if (currentKey == key && (connection == null || state != ConnectionState.CLOSED)) {
                        if (state == ConnectionState.CONNECTED && speed != NetworkSpeed.FULL) connection?.throttle(speed.throttle)
                        updateStatus(ConnectionStatus(key, state, message))
                    }
                }
            },
        )
        connection = conn
        conn.start()
    }

    fun reconnect() {
        val key = currentKey ?: return
        val kept = speed
        currentKey = null
        select(key)
        speed = kept
    }

    val supportsDatabase: Boolean get() = connection?.supportsDatabase == true

    val supportsThrottling: Boolean get() = connection?.supportsThrottling == true

    var speed = NetworkSpeed.FULL
        set(value) {
            if (field == value) return
            field = value
            connection?.throttle(value.throttle)
        }

    fun request(request: DbRequest, onResult: (DbResult) -> Unit) {
        val key = currentKey
        val conn = connection
        if (conn == null) {
            onResult(DbResult.Error("Not connected to the app"))
            return
        }
        conn.request(request).thenAccept { result ->
            mainThread.execute { if (currentKey == key) onResult(result) }
        }
    }

    fun clear(key: SessionKey) {
        val changes = StoreChanges()
        store.clear(key, changes)
        listeners.forEach { it.entriesChanged(changes) }
    }

    fun drain() {
        if (incoming.isEmpty()) return
        val changes = StoreChanges()
        var n = 0
        while (n < 5000) {
            val (key, envelope) = incoming.poll() ?: break
            store.apply(key, envelope, changes)
            n++
        }
        if (!changes.isEmpty) listeners.forEach { it.entriesChanged(changes) }
    }

    override fun close() {
        monitor.stop()
        connection?.close()
        connection = null
    }

    private fun updateSnapshot(snap: DeviceSnapshot) {
        val becameAvailable = !snapshot.available && snap.available
        snapshot = snap
        listeners.forEach { it.devicesChanged(snap) }
        if (becameAvailable && currentKey != null && connection == null) reconnect()
    }

    private fun updateStatus(s: ConnectionStatus) {
        status = s
        listeners.forEach { it.connectionChanged(s) }
    }
}
