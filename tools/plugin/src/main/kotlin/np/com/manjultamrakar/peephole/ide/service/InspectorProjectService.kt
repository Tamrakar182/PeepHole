package np.com.manjultamrakar.peephole.ide.service

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import np.com.manjultamrakar.peephole.engine.connection.ConnectionStatus
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.InspectorClient
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.engine.model.SessionStore
import np.com.manjultamrakar.peephole.ide.settings.InspectorSettings
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.transport.adb.AdbLocator
import np.com.manjultamrakar.peephole.transport.adb.AdbTransport
import np.com.manjultamrakar.peephole.transport.hub.HubTransport
import java.io.File
import javax.swing.Timer

@Service(Service.Level.PROJECT)
class InspectorProjectService(private val project: Project) : Disposable {
    private val adb = AdbTransport("ADB not found. Set its path in Settings | Tools | Peephole.", HubTransport.PORT) {
        AdbLocator.find(InspectorSettings.getInstance().state.adbPath, ::studioSdkDir, project.basePath?.let(::File))
    }
    private val client = InspectorClient(
        transports = listOf(adb, HubTransport()),
        mainThread = { task -> ApplicationManager.getApplication().invokeLater(task, project.disposed) },
        maxEntries = { InspectorSettings.getInstance().state.maxEntries },
    )
    private val drainTimer = Timer(150) { client.drain() }

    val store: SessionStore get() = client.store
    val snapshot: DeviceSnapshot get() = client.snapshot
    val status: ConnectionStatus get() = client.status
    val currentKey: SessionKey? get() = client.currentKey

    val supportsDatabase: Boolean get() = client.supportsDatabase
    val supportsThrottling: Boolean get() = client.supportsThrottling
    var speed: NetworkSpeed by client::speed

    init {
        drainTimer.start()
        client.start()
    }

    fun addListener(listener: InspectorClient.Listener, parent: Disposable) {
        client.addListener(listener)
        Disposer.register(parent) { client.removeListener(listener) }
    }

    fun setPollingFast(fast: Boolean) = client.setPollingFast(fast)

    fun refreshDevices() = client.refreshDevices()

    fun approve(serial: String) = client.approve(serial)

    fun select(key: SessionKey?) {
        if (key != null && key != currentKey) {
            InspectorSettings.getInstance().state.apply {
                lastSerial = key.serial
                lastProcess = key.processName
            }
        }
        client.select(key)
    }

    fun reconnect() = client.reconnect()

    fun request(request: DbRequest, onResult: (DbResult) -> Unit) = client.request(request, onResult)

    fun clear(key: SessionKey) = client.clear(key)

    override fun dispose() {
        drainTimer.stop()
        client.close()
    }

    private fun studioSdkDir(): File? = try {
        val cls = Class.forName("com.android.tools.idea.sdk.IdeSdks")
        val instance = cls.getMethod("getInstance").invoke(null)
        cls.getMethod("getAndroidSdkPath").invoke(instance) as? File
    } catch (_: Throwable) {
        null
    }
}
