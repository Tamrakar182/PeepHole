package np.com.manjultamrakar.peephole.engine.connection

import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class DeviceMonitor(
    private val transports: List<Transport>,
    private val onSnapshot: (DeviceSnapshot) -> Unit,
) {
    private val executor = Executors.newSingleThreadScheduledExecutor(daemonThreads("Peephole device monitor"))

    @Volatile
    var fast: Boolean = true

    @Volatile
    private var owners = emptyMap<String, Transport>()
    private var lastPoll = 0L

    fun start() {
        executor.scheduleWithFixedDelay({ tick() }, 0, 1, TimeUnit.SECONDS)
    }

    fun refreshNow() {
        executor.execute {
            lastPoll = 0
            tick()
        }
    }

    fun approve(serial: String) = executor.execute {
        try {
            transportOf(serial).approve(serial)
        } catch (_: IOException) {
        }
        lastPoll = 0
        tick()
    }

    fun stop() {
        executor.execute { transports.forEach { it.close() } }
        executor.shutdown()
    }

    fun transportOf(serial: String): Transport = owners[serial] ?: transports.first()

    private fun tick() {
        val now = System.currentTimeMillis()
        val interval = if (fast) 2_000 else 8_000
        if (now - lastPoll < interval) return
        lastPoll = now
        val snapshots = transports.map { t ->
            val snapshot = try {
                t.poll()
            } catch (e: Exception) {
                DeviceSnapshot(emptyList(), e.message ?: e.toString())
            }
            if (snapshot.devices.isNotEmpty()) owners = owners + snapshot.devices.associate { it.serial to t }
            snapshot
        }
        if (executor.isShutdown) return
        onSnapshot(
            DeviceSnapshot(
                devices = snapshots.flatMap { it.devices },
                error = if (snapshots.any { it.devices.isNotEmpty() }) null else snapshots.mapNotNull { it.error }.joinToString("\n").ifEmpty { null },
                available = snapshots.any { it.available },
            ),
        )
    }
}
