package np.com.manjultamrakar.peephole.core

import np.com.manjultamrakar.peephole.PeepholeConfig
import np.com.manjultamrakar.peephole.capture.Throttling
import np.com.manjultamrakar.peephole.database.DatabaseInspector
import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.platform.Lock
import np.com.manjultamrakar.peephole.platform.currentTimeMillis
import np.com.manjultamrakar.peephole.platform.logLine
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.FEATURE_THROTTLING
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import kotlin.concurrent.Volatile

internal fun interface EventSink {
    fun send(envelope: Envelope)
}

internal class EventHub(discoverDatabases: () -> List<DatabaseSource>) {
    @Volatile
    var config = PeepholeConfig()

    @Volatile
    var identity: InspectorEvent.Hello? = null

    val databases = DatabaseInspector(discoverDatabases)

    private val lock = Lock()
    private val buffer = ArrayDeque<Envelope>()
    private var seq = 0L
    private var ids = 0L
    private val summary = EventSummary()
    private var throttledBy: EventSink? = null

    @Volatile
    private var sinks = emptyList<EventSink>()

    @Volatile
    private var listeners = emptyList<(InspectorEvent) -> Unit>()

    fun nextId(): Long = lock.withLock { ++ids }

    fun addListener(listener: (InspectorEvent) -> Unit) = lock.withLock { listeners = listeners + listener }

    fun removeListener(listener: (InspectorEvent) -> Unit) = lock.withLock { listeners = listeners - listener }

    fun clear() = lock.withLock { buffer.clear() }

    fun emit(event: InspectorEvent) {
        val cfg = config
        if (!cfg.enabled) return
        lock.withLock {
            val envelope = Envelope(++seq, event)
            buffer.addLast(envelope)
            while (buffer.size > cfg.bufferSize.coerceAtLeast(1)) buffer.removeFirst()
            for (sink in sinks) sink.send(envelope)
        }
        for (l in listeners) {
            try {
                l(event)
            } catch (_: Throwable) {
            }
        }
        if (cfg.logToLogcat) lock.withLock { summary.describe(event) }?.let { logLine(cfg.logcatTag, it) }
    }

    fun attach(sink: EventSink): List<Envelope> = lock.withLock {
        sinks = sinks + sink
        buffer.toList()
    }

    fun detach(sink: EventSink) = lock.withLock {
        sinks = sinks - sink
        if (throttledBy === sink) {
            throttledBy = null
            Throttling.apply(Throttle.NONE)
        }
    }

    fun throttle(sink: EventSink, line: String): Boolean {
        val throttle = ThrottleCodec.decode(line) ?: return false
        lock.withLock {
            throttledBy = sink
            Throttling.apply(throttle)
        }
        return true
    }

    fun hello(): InspectorEvent.Hello? = identity?.copy(
        timestamp = currentTimeMillis(),
        features = listOfNotNull(FEATURE_DATABASE.takeIf { config.inspectDatabases }, FEATURE_THROTTLING),
    )

    fun handle(request: DbRequest): DbResult =
        if (config.inspectDatabases) databases.handle(request) else DbResult.Error("Database inspection is turned off in PeepholeConfig")
}
