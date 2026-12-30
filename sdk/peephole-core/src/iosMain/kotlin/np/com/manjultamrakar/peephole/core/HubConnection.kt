package np.com.manjultamrakar.peephole.core

import np.com.manjultamrakar.peephole.platform.logLine
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionWebSocketCloseCodeNormalClosure
import platform.Foundation.NSURLSessionWebSocketMessage
import platform.Foundation.NSURLSessionWebSocketTask
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSEC_PER_MSEC
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_time

internal class HubConnection(private val url: String, private val hub: EventHub) {
    private val queue = dispatch_queue_create("np.com.manjultamrakar.peephole.hub", null)
    private val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
            protocolClasses = emptyList<Any>()
        },
    )
    private var attempt: Attempt? = null
    private var stopped = false
    private var backoffMs = MIN_BACKOFF_MS
    private var reportedFailure = false

    fun start() = dispatch_async(queue) { connect() }

    fun stop() = dispatch_async(queue) {
        stopped = true
        attempt?.end()
        session.invalidateAndCancel()
    }

    private fun connect() {
        if (stopped) return
        attempt = Attempt().also { it.begin() }
    }

    private fun retry(reason: String) {
        attempt = null
        if (stopped) return
        if (!reportedFailure) logLine("Peephole", "Waiting for the Peephole tools at $url ($reason)")
        reportedFailure = true
        after(backoffMs) { connect() }
        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
    }

    private fun after(ms: Long, block: () -> Unit) =
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * NSEC_PER_MSEC.toLong()), queue, block)

    private inner class Attempt : EventSink {
        private val task: NSURLSessionWebSocketTask = session.webSocketTaskWithURL(NSURL(string = url)).apply {
            maximumMessageSize = MAX_MESSAGE
            taskDescription = TASK_NAME
        }

        private val outbox = ArrayDeque<() -> String>()
        private var sending = false
        private var ended = false
        private var alive = true

        fun begin() {
            task.resume()
            val hello = hub.hello() ?: return fail("not started")
            task.sendMessage(NSURLSessionWebSocketMessage(string = EventCodec.encode(Envelope(0, hello)))) { error ->
                dispatch_async(queue) { if (error != null) fail(error) else connected() }
            }
            receive()
        }

        fun end() {
            if (ended) return
            ended = true
            hub.detach(this)
            outbox.clear()
            task.cancelWithCloseCode(NSURLSessionWebSocketCloseCodeNormalClosure, null)
        }

        override fun send(envelope: Envelope) = dispatch_async(queue) {
            if (outbox.size < MAX_QUEUED) enqueue { EventCodec.encode(envelope) }
        }

        private fun connected() {
            if (ended) return
            backoffMs = MIN_BACKOFF_MS
            reportedFailure = false
            hub.attach(this).forEach { enqueue { EventCodec.encode(it) } }
            checkAlive()
        }

        private fun enqueue(line: () -> String) {
            if (ended) return
            outbox.addLast(line)
            pump()
        }

        private fun pump() {
            if (sending || ended) return
            val line = outbox.removeFirstOrNull() ?: return
            sending = true
            task.sendMessage(NSURLSessionWebSocketMessage(string = line())) { error ->
                dispatch_async(queue) {
                    sending = false
                    if (error != null) fail(error) else pump()
                }
            }
        }

        private fun receive() {
            task.receiveMessageWithCompletionHandler { message, error ->
                dispatch_async(queue) {
                    if (ended) return@dispatch_async
                    if (error != null) return@dispatch_async fail(error)
                    message?.string?.let(::answer)
                    receive()
                }
            }
        }

        private fun answer(line: String) {
            if (hub.throttle(this, line)) return
            val (id, request) = DbCodec.decodeRequest(line) ?: return
            dispatch_async(dispatch_get_global_queue(0, 0u)) {
                val result = request?.let(hub::handle) ?: DbResult.Error("Not supported by this version of the Peephole library")
                val reply = DbCodec.encodeResult(id, result)
                dispatch_async(queue) { enqueue { reply } }
            }
        }

        private fun checkAlive() {
            if (ended) return
            if (!alive) return fail("no answer")
            alive = false
            task.sendPingWithPongReceiveHandler { error ->
                dispatch_async(queue) { if (error != null) fail(error) else alive = true }
            }
            after(PING_MS) { checkAlive() }
        }

        private fun fail(error: NSError) = fail(error.localizedDescription)

        private fun fail(reason: String) {
            if (ended) return
            end()
            retry(reason)
        }
    }

    companion object {
        const val TASK_NAME = "np.com.manjultamrakar.peephole.hub"
        private const val MIN_BACKOFF_MS = 500L
        private const val MAX_BACKOFF_MS = 4_000L
        private const val PING_MS = 10_000L
        private const val MAX_QUEUED = 10_000
        private const val MAX_MESSAGE = 64L * 1024 * 1024
    }
}
