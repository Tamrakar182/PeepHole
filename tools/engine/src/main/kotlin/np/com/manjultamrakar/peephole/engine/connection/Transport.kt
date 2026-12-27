package np.com.manjultamrakar.peephole.engine.connection

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

data class DeviceState(
    val serial: String,
    val displayName: String,
    val isOnline: Boolean,
    val apps: List<String>,
    val needsApproval: Boolean = false,
)

data class DeviceSnapshot(
    val devices: List<DeviceState>,
    val error: String? = null,
    val available: Boolean = true,
)

interface Transport : AutoCloseable {
    fun poll(): DeviceSnapshot

    fun open(serial: String, processName: String): AppLink

    fun approve(serial: String) = Unit

    override fun close() = Unit
}

interface AppLink : Closeable {
    val input: InputStream
    val output: OutputStream
}
