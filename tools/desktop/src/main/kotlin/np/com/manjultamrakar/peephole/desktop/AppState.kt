package np.com.manjultamrakar.peephole.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import javax.swing.SwingUtilities
import javax.swing.Timer
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.engine.model.EntryFilter
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.StoreChanges
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult

enum class Screen(val title: String, val icon: ImageVector) {
    NETWORK("Network", Icons.Network), DATABASE("Database", Icons.Database), CONNECT("Connect", Icons.Connect), SETTINGS("Settings", Icons.Settings),
    LICENSES("Open source licenses", Icons.Settings)
}

enum class ThemeChoice(val title: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

class AppState(transports: List<Transport>, val preferences: Preferences) : AutoCloseable {
    private val client = InspectorClient(transports, SwingUtilities::invokeLater)
    private val drainTimer = Timer(150) { client.drain() }

    var snapshot by mutableStateOf(client.snapshot)
        private set
    var status by mutableStateOf(client.status)
        private set

    var revision by mutableIntStateOf(0)
        private set
    var paused by mutableStateOf(false)
        private set

    private var chosenSpeed by mutableStateOf(client.speed)
    var speed: NetworkSpeed
        get() = chosenSpeed
        set(value) {
            chosenSpeed = value
            client.speed = value
        }

    var ignored by mutableStateOf(emptySet<String>())

    var screen by mutableStateOf(Screen.NETWORK)

    var filter by mutableStateOf(EntryFilter())
    var filterFocusRequests by mutableIntStateOf(0)
        private set
    var selectedId by mutableStateOf<String?>(null)
    var headersOpen by mutableStateOf(true)

    private var chosenTheme by mutableStateOf(ThemeChoice.entries.firstOrNull { it.name == preferences.theme } ?: ThemeChoice.SYSTEM)
    var theme: ThemeChoice
        get() = chosenTheme
        set(value) {
            chosenTheme = value
            preferences.theme = value.name
        }

    var detailsTab by mutableStateOf("")

    var sql by mutableStateOf("")

    val key: SessionKey? get() = status.key

    init {
        client.addListener(object : InspectorClient.Listener {
            override fun devicesChanged(snapshot: DeviceSnapshot) {
                this@AppState.snapshot = snapshot
                chooseApp()
            }
            override fun connectionChanged(status: ConnectionStatus) {
                if (status.key != this@AppState.status.key) selectedId = null
                this@AppState.status = status
                chosenSpeed = client.speed
            }
            override fun entriesChanged(changes: StoreChanges) {
                revision++
            }
        })
    }

    fun start() {
        drainTimer.start()
        client.start()
    }

    fun entries(): List<NetworkEntry> {
        revision
        return key?.let { client.store.session(it).entries }.orEmpty()
    }

    private fun chooseApp() {
        if (client.currentKey != null) return
        val apps = snapshot.devices.flatMap { d -> d.apps.map { SessionKey(d.serial, it) } }
        val last = SessionKey(preferences.lastSerial, preferences.lastProcess)
        (apps.firstOrNull { it == last } ?: apps.firstOrNull())?.let(client::select)
    }

    fun select(key: SessionKey) {
        preferences.lastSerial = key.serial
        preferences.lastProcess = key.processName
        client.select(key)
    }

    fun approve(serial: String) = client.approve(serial)

    fun focusFilter() {
        screen = Screen.NETWORK
        filterFocusRequests++
    }

    fun refresh() {
        client.refreshDevices()
        client.reconnect()
        chosenSpeed = client.speed
    }

    fun pause(paused: Boolean) {
        this.paused = paused
        client.store.recording = !paused
    }

    fun clear() {
        key?.let(client::clear)
    }

    val connected: Boolean get() = status.state == ConnectionState.CONNECTED
    val supportsThrottling: Boolean get() = connected && client.supportsThrottling
    val supportsDatabase: Boolean get() = client.supportsDatabase

    fun request(request: DbRequest, onResult: (DbResult) -> Unit) = client.request(request, onResult)

    override fun close() {
        drainTimer.stop()
        client.close()
    }
}
