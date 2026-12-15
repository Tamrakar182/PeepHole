package np.com.manjultamrakar.peephole.core

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.util.Log
import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import java.io.BufferedWriter
import java.io.IOException
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Listens on an abstract unix socket, streams newline-delimited JSON events to each connected IDE and
 * answers its database requests.
 * Only adb shell (uid 2000), root, and this app's own uid may connect.
 */
internal class InspectorServer(private val socketName: String) {

    @Volatile
    private var running = false
    private var serverSocket: LocalServerSocket? = null
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread({ acceptLoop() }, "Peephole-server").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        thread?.interrupt()
    }

    private fun acceptLoop() {
        var backoffMs = 1000L
        while (running) {
            try {
                val ss = LocalServerSocket(socketName)
                serverSocket = ss
                backoffMs = 1000L
                while (running) {
                    val socket = ss.accept()
                    if (!isAllowed(socket)) {
                        socket.close()
                        continue
                    }
                    ClientConnection(socket).start()
                }
            } catch (e: IOException) {
                if (!running) return
                Log.w(TAG, "Inspector socket '$socketName' unavailable: ${e.message}. Retrying.")
                try {
                    Thread.sleep(backoffMs)
                } catch (_: InterruptedException) {
                    return
                }
                backoffMs = (backoffMs * 2).coerceAtMost(30_000)
            }
        }
    }

    private fun isAllowed(socket: LocalSocket): Boolean = try {
        val uid = socket.peerCredentials.uid
        uid == 0 || uid == SHELL_UID || uid == Process.myUid()
    } catch (_: IOException) {
        false
    }

    private class ClientConnection(private val socket: LocalSocket) : Peephole.Sink {
        /** Lines to send, encoded lazily on the writer thread. */
        private val queue = LinkedBlockingQueue<() -> String>(QUEUE_CAPACITY)

        @Volatile
        private var open = true

        fun start() {
            Thread({ writeLoop() }, "Peephole-client").apply {
                isDaemon = true
                start()
            }
            Thread({ readLoop() }, "Peephole-requests").apply {
                isDaemon = true
                start()
            }
        }

        override fun send(envelope: Envelope) {
            // Never block the app's network threads; drop events for a stalled client.
            if (open) queue.offer { EventCodec.encode(envelope) }
        }

        private fun readLoop() {
            try {
                val reader = socket.inputStream.bufferedReader()
                while (open) {
                    val line = reader.readLine() ?: break
                    val (id, request) = DbCodec.decodeRequest(line) ?: continue
                    val result = request?.let(Peephole::handle)
                        ?: DbResult.Error("Not supported by this version of the Peephole library")
                    val reply = DbCodec.encodeResult(id, result)
                    // Unlike events, replies must not be dropped.
                    while (open && !queue.offer({ reply }, 1, TimeUnit.SECONDS)) Unit
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            }
        }

        private fun writeLoop() {
            try {
                val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8), 64 * 1024)
                Peephole.hello()?.let { hello ->
                    writer.write(EventCodec.encode(Envelope(0, hello)))
                    writer.write("\n")
                    writer.flush()
                }
                val replay = Peephole.attach(this)
                for (envelope in replay) {
                    writer.write(EventCodec.encode(envelope))
                    writer.write("\n")
                }
                writer.flush()
                while (open) {
                    val next = queue.poll(HEARTBEAT_SECONDS, TimeUnit.SECONDS)
                    if (next == null) {
                        // Blank line = heartbeat; lets both ends notice dead connections.
                        writer.write("\n")
                        writer.flush()
                        continue
                    }
                    writer.write(next())
                    writer.write("\n")
                    if (queue.isEmpty()) writer.flush()
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
            } finally {
                open = false
                Peephole.detach(this)
                try {
                    socket.close()
                } catch (_: IOException) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "Peephole"
        private const val SHELL_UID = 2000
        private const val QUEUE_CAPACITY = 10_000
        private const val HEARTBEAT_SECONDS = 5L
    }
}
