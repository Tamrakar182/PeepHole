package np.com.manjultamrakar.peephole.capture

import np.com.manjultamrakar.peephole.platform.Lock
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/** Used by the client integrations. Not for direct use. */
object Throttling {
    private val lock = Lock()

    @Volatile
    private var link = SlowLink(Throttle.NONE)

    @Volatile
    private var listener: ((String) -> Unit)? = null

    val isActive: Boolean get() = link.throttle.isActive
    val isOffline: Boolean get() = link.throttle.offline

    /** Milliseconds to wait before a request is sent. */
    fun requestDelay(bodyBytes: Long): Long = link.run { throttle.latencyMs + upload.reserve(bodyBytes) }

    /** Milliseconds to wait before the app may see [bytes] of a response. */
    fun downloadDelay(bytes: Long): Long = link.download.reserve(bytes)

    /** Most bytes to pass on at once, so that data arrives steadily. */
    val chunkBytes: Int get() = link.download.chunkBytes

    /** Reports every change, starting with the current state, in the format of [ThrottleCodec]. */
    fun observe(listener: ((String) -> Unit)?) = lock.withLock {
        this.listener = listener
        listener?.invoke(ThrottleCodec.encode(link.throttle))
    }

    fun apply(throttle: Throttle) = lock.withLock {
        if (throttle != link.throttle) {
            link = SlowLink(throttle)
            listener?.invoke(ThrottleCodec.encode(throttle))
        }
    }
}

private class SlowLink(val throttle: Throttle) {
    val upload = Lane(throttle.uploadKbps)
    val download = Lane(throttle.downloadKbps)
}

internal class Lane(kbps: Long, private val nowMicros: () -> Long = monotonicMicros()) {
    private val bytesPerSecond = kbps * 1000 / 8
    private val lock = Lock()
    private var freeAt = 0L

    val chunkBytes: Int = if (kbps <= 0) MAX_CHUNK else (bytesPerSecond / 10).coerceIn(MIN_CHUNK.toLong(), MAX_CHUNK.toLong()).toInt()

    fun reserve(bytes: Long): Long {
        if (bytesPerSecond <= 0 || bytes <= 0) return 0
        return lock.withLock {
            val now = nowMicros()
            freeAt = maxOf(now, freeAt) + bytes * 1_000_000 / bytesPerSecond
            (freeAt - now) / 1000
        }
    }

    private companion object {
        const val MIN_CHUNK = 512
        const val MAX_CHUNK = 64 * 1024
    }
}

private fun monotonicMicros(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMicroseconds }
}
