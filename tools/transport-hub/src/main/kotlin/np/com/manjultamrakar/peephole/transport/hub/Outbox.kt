package np.com.manjultamrakar.peephole.transport.hub

import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

internal class Outbox(name: String, private val write: (String?) -> Unit, private val disconnect: () -> Unit) {
    private val queue = LinkedBlockingQueue<String>(CAPACITY)

    @Volatile
    private var open = true
    private val thread = Thread({ loop() }, name).apply { isDaemon = true }

    fun start() = thread.start()

    fun send(line: String) {
        if (open && !queue.offer(line)) {
            close()
            disconnect()
        }
    }

    fun close() {
        open = false
        thread.interrupt()
    }

    private fun loop() {
        try {
            while (open) write(queue.poll(HEARTBEAT_SECONDS, TimeUnit.SECONDS))
        } catch (_: IOException) {
        } catch (_: InterruptedException) {
        } finally {
            open = false
            disconnect()
        }
    }

    private companion object {
        const val CAPACITY = 10_000
        const val HEARTBEAT_SECONDS = 5L
    }
}
