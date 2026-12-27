package np.com.manjultamrakar.peephole

import android.content.Context
import np.com.manjultamrakar.peephole.core.EventHub
import np.com.manjultamrakar.peephole.core.InspectorServer
import np.com.manjultamrakar.peephole.core.LIBRARY_VERSION
import np.com.manjultamrakar.peephole.core.ProcessInfo
import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.database.SQLiteFileSource
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.protocol.SOCKET_PREFIX

/** Starts by itself. Call [init] only for a custom [PeepholeConfig] or when auto-init is disabled. */
actual object Peephole {

    @Volatile
    private var appContext: Context? = null

    private val hub = EventHub { appContext?.let(SQLiteFileSource::discover).orEmpty() }

    @Volatile
    private var server: InspectorServer? = null

    private val idPrefix: String by lazy { ProcessInfo.pid().toString(36) }

    @JvmStatic
    actual var config: PeepholeConfig
        get() = hub.config
        set(value) {
            hub.config = value
        }

    /** Starts the inspector, optionally with a new [config]. Safe to call again. */
    @JvmStatic
    @JvmOverloads
    fun init(context: Context, config: PeepholeConfig = this.config) {
        this.config = config
        if (!config.enabled || server != null) return
        synchronized(this) {
            if (server != null) return
            val app = context.applicationContext ?: context
            appContext = app
            val processName = ProcessInfo.processName(app)
            val appName = try {
                app.applicationInfo.loadLabel(app.packageManager).toString()
            } catch (_: Exception) {
                null
            }
            hub.identity = InspectorEvent.Hello(
                timestamp = System.currentTimeMillis(),
                protocolVersion = PROTOCOL_VERSION,
                packageName = app.packageName,
                processName = processName,
                appName = appName,
                pid = ProcessInfo.pid(),
                libraryVersion = LIBRARY_VERSION,
            )
            server = InspectorServer(SOCKET_PREFIX + processName, hub).also { it.start() }
        }
    }

    /** Stops the socket server. Captured events are kept. */
    @JvmStatic
    fun shutdown() {
        synchronized(this) {
            server?.stop()
            server = null
        }
    }

    @JvmStatic
    actual val isEnabled: Boolean get() = config.enabled

    /** Unique id for a call / WebSocket within this process. */
    @JvmStatic
    actual fun newId(): String = "$idPrefix-${hub.nextId()}"

    /** Observes every captured event in this process. */
    @JvmStatic
    actual fun addEventListener(listener: (InspectorEvent) -> Unit) = hub.addListener(listener)

    @JvmStatic
    actual fun removeEventListener(listener: (InspectorEvent) -> Unit) = hub.removeListener(listener)

    /** Clears the replay buffer. */
    @JvmStatic
    actual fun clear() = hub.clear()

    /** Records an event. Used by the client integrations. */
    @JvmStatic
    actual fun emit(event: InspectorEvent) = hub.emit(event)

    /**
     * Exposes a database through the app's own connection. Not needed for SQLite files; for Room use `peephole-room`.
     */
    @JvmStatic
    actual fun registerDatabase(source: DatabaseSource) = hub.databases.register(source)

    @JvmStatic
    actual fun unregisterDatabase(name: String) = hub.databases.unregister(name)
}
