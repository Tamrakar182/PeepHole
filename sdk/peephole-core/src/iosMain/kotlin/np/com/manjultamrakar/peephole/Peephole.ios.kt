package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.core.AppleDevice
import np.com.manjultamrakar.peephole.core.EventHub
import np.com.manjultamrakar.peephole.core.HubConnection
import np.com.manjultamrakar.peephole.core.LIBRARY_VERSION
import np.com.manjultamrakar.peephole.database.AppleDatabases
import np.com.manjultamrakar.peephole.database.AppleStoreEditor
import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.platform.Lock
import np.com.manjultamrakar.peephole.platform.logLine
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo
import kotlin.concurrent.Volatile

/** Call [start] in debug builds before the first network call. Swift apps use the `Peephole` package instead. */
actual object Peephole {
    private val files = AppleDatabases()
    private val hub = EventHub(files::discover)
    private val lock = Lock()
    private var connection: HubConnection? = null

    @Volatile
    private var started = false

    private val idPrefix = NSProcessInfo.processInfo.processIdentifier.toString(36)

    actual var config: PeepholeConfig
        get() = hub.config
        set(value) {
            hub.config = value
        }

    /** Starts capturing. [host] is your computer's address, by default `PeepholeHost` in Info.plist on real devices. */
    fun start(config: PeepholeConfig = this.config, host: String? = null, port: Int = DEFAULT_PORT) {
        this.config = config
        if (!config.enabled) return
        lock.withLock { if (!started) begin(host, port) }
    }

    private fun begin(host: String?, port: Int) {
        started = true
        val bundle = NSBundle.mainBundle
        hub.identity = InspectorEvent.Hello(
            timestamp = 0,
            protocolVersion = PROTOCOL_VERSION,
            packageName = bundle.bundleIdentifier ?: NSProcessInfo.processInfo.processName,
            processName = bundle.bundleIdentifier ?: NSProcessInfo.processInfo.processName,
            appName = (bundle.objectForInfoDictionaryKey("CFBundleDisplayName") ?: bundle.objectForInfoDictionaryKey("CFBundleName")) as? String,
            pid = NSProcessInfo.processInfo.processIdentifier,
            libraryVersion = LIBRARY_VERSION,
            device = AppleDevice.info(),
        )
        val address = host
            ?: "127.0.0.1".takeIf { AppleDevice.isSimulator }
            ?: (bundle.objectForInfoDictionaryKey("PeepholeHost") as? String)?.takeIf { it.isNotBlank() }
        if (address == null) {
            logLine("Peephole", "Not connected: add your computer's address to Info.plist as PeepholeHost, or pass it to start().")
            return
        }
        connection = HubConnection("ws://$address:$port/app", hub).also { it.start() }
    }

    /** Stops capturing and disconnects. Captured events are kept. */
    fun shutdown() = lock.withLock {
        connection?.stop()
        connection = null
        started = false
    }

    actual val isEnabled: Boolean get() = started && config.enabled

    actual fun newId(): String = "$idPrefix-${hub.nextId()}"

    actual fun addEventListener(listener: (InspectorEvent) -> Unit) = hub.addListener(listener)

    actual fun removeEventListener(listener: (InspectorEvent) -> Unit) = hub.removeListener(listener)

    actual fun clear() = hub.clear()

    actual fun emit(event: InspectorEvent) {
        if (started) hub.emit(event)
    }

    /** Adds a SQLite file outside Documents and Library, such as one in an app group. Others are found by themselves. */
    fun addDatabaseFile(path: String) = files.add(path)

    /** Used by the `Peephole` Swift package. Not for direct use. */
    fun addStore(path: String, editor: AppleStoreEditor) = files.add(path, editor)

    /** Exposes a database through the app's own connection. Not needed for SQLite files. */
    actual fun registerDatabase(source: DatabaseSource) = hub.databases.register(source)

    actual fun unregisterDatabase(name: String) = hub.databases.unregister(name)

    const val DEFAULT_PORT: Int = 47800
}
