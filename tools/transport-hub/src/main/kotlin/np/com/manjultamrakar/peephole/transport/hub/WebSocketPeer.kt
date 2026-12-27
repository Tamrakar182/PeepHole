package np.com.manjultamrakar.peephole.transport.hub

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64

internal class WebSocketPeer(input: InputStream, private val output: OutputStream) {
    private val input = DataInputStream(input)

    fun accept(key: String) {
        val digest = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray())
        synchronized(output) {
            output.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${Base64.getEncoder().encodeToString(digest)}\r\n\r\n").toByteArray(),
            )
            output.flush()
        }
    }

    fun read(): String? {
        val message = ByteArrayOutputStream()
        while (true) {
            val first = try {
                input.readUnsignedByte()
            } catch (_: EOFException) {
                return null
            }
            val second = input.readUnsignedByte()
            if (first and 0x70 != 0) throw IOException("Unsupported WebSocket extension")
            if (second and 0x80 == 0) throw IOException("Unmasked frame from a client")
            var length = (second and 0x7f).toLong()
            if (length == 126L) length = input.readUnsignedShort().toLong() else if (length == 127L) length = input.readLong()
            if (length < 0 || message.size() + length > MAX_MESSAGE) throw IOException("Message too long")
            val mask = ByteArray(4).also(input::readFully)
            val payload = ByteArray(length.toInt()).also(input::readFully)
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (first and 0x0f) {
                CONTINUATION, TEXT -> {
                    message.write(payload)
                    if (first and FIN != 0) return message.toByteArray().decodeToString()
                }
                CLOSE -> {
                    frame(CLOSE, payload)
                    return null
                }
                PING -> frame(PONG, payload)
                PONG -> Unit
                else -> throw IOException("Unsupported frame")
            }
        }
    }

    fun send(text: String) = frame(TEXT, text.toByteArray())

    fun ping() = frame(PING, ByteArray(0))

    private fun frame(opcode: Int, payload: ByteArray) = synchronized(output) {
        val header = ByteArrayOutputStream()
        header.write(FIN or opcode)
        when {
            payload.size < 126 -> header.write(payload.size)
            payload.size < 65536 -> {
                header.write(126)
                header.write(payload.size ushr 8)
                header.write(payload.size)
            }
            else -> {
                header.write(127)
                for (shift in 56 downTo 0 step 8) header.write((payload.size.toLong() ushr shift).toInt())
            }
        }
        output.write(header.toByteArray())
        output.write(payload)
        output.flush()
    }

    private companion object {
        const val FIN = 0x80
        const val CONTINUATION = 0
        const val TEXT = 1
        const val CLOSE = 8
        const val PING = 9
        const val PONG = 10
        const val MAX_MESSAGE = 64L * 1024 * 1024
    }
}
