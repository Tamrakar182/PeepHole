package np.com.manjultamrakar.peephole.capture

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.core.HubConnection
import np.com.manjultamrakar.peephole.platform.currentTimeMillis
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.GraphQLInfo
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import platform.Foundation.NSData
import platform.posix.memcpy

/** Used by the `Peephole` Swift package. Not for direct use. */
object AppleCapture {
    val maxBodyBytes: Long get() = Peephole.config.maxBodyBytes

    val ownTaskName: String get() = HubConnection.TASK_NAME

    fun request(method: String, url: String, headers: Map<String, String>, body: NSData?, bodySize: Long, omittedReason: String?): String? {
        if (!Peephole.isEnabled) return null
        val id = Peephole.newId()
        val captured = BodyCapture.headers(headers.toList())
        val contentType = contentTypeOf(headers)
        val content = body(body, bodySize, contentType, omittedReason)
        Peephole.emit(
            InspectorEvent.HttpRequest(
                id, currentTimeMillis(), method, url, captured, content,
                GraphQLDetector.detect(method, url, captured, contentType, content?.text), ClientLibrary.URLSESSION,
            ),
        )
        return id
    }

    fun response(
        id: String,
        code: Int,
        message: String,
        protocolName: String?,
        headers: Map<String, String>,
        body: NSData?,
        bodySize: Long,
        omittedReason: String?,
        durationMs: Long,
    ) = Peephole.emit(
        InspectorEvent.HttpResponse(
            id, currentTimeMillis(), code, message, protocolName, BodyCapture.headers(headers.toList()),
            body(body, bodySize, contentTypeOf(headers), omittedReason), durationMs,
        ),
    )

    fun failure(id: String, error: String, durationMs: Long) = Peephole.emit(InspectorEvent.HttpFailure(id, currentTimeMillis(), error, durationMs))

    fun webSocketConnect(url: String, headers: Map<String, String>): String? {
        if (!Peephole.isEnabled) return null
        val id = Peephole.newId()
        Peephole.emit(InspectorEvent.WsConnect(id, currentTimeMillis(), url, BodyCapture.headers(headers.toList()), ClientLibrary.URLSESSION))
        return id
    }

    fun webSocketOpen(id: String, code: Int, headers: Map<String, String>) =
        Peephole.emit(InspectorEvent.WsOpen(id, currentTimeMillis(), code, BodyCapture.headers(headers.toList())))

    fun webSocketText(id: String, sent: Boolean, text: String) {
        val bytes = text.encodeToByteArray()
        val (label, graphql) = GraphQLDetector.describeWsMessage(text)
        frame(id, sent, FrameType.TEXT, bytes.copyOf(minOf(bytes.size.toLong(), Peephole.config.maxFrameBytes).toInt()), bytes.size.toLong(), "text/plain; charset=utf-8", label, graphql)
    }

    fun webSocketData(id: String, sent: Boolean, data: NSData) =
        frame(id, sent, FrameType.BINARY, data.toByteArray(Peephole.config.maxFrameBytes), data.length.toLong(), "application/octet-stream", null, null)

    fun webSocketClosed(id: String, code: Int, reason: String) = Peephole.emit(InspectorEvent.WsClosed(id, currentTimeMillis(), code, reason))

    fun webSocketFailure(id: String, error: String) = Peephole.emit(InspectorEvent.WsFailure(id, currentTimeMillis(), error, null))

    private fun frame(
        id: String, sent: Boolean, type: FrameType, bytes: ByteArray, size: Long, contentType: String, label: String?,
        graphql: GraphQLInfo?,
    ) = Peephole.emit(
        InspectorEvent.WsFrame(
            id, currentTimeMillis(), if (sent) Direction.SENT else Direction.RECEIVED, type,
            BodyCapture.fromBytes(bytes, contentType, size, Peephole.config.maxFrameBytes), label, graphql,
        ),
    )

    private fun contentTypeOf(headers: Map<String, String>) = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value

    private fun body(data: NSData?, size: Long, contentType: String?, omittedReason: String?): Body? = when {
        omittedReason != null -> BodyCapture.omitted(omittedReason, contentType, size)
        data == null -> null
        else -> BodyCapture.fromBytes(data.toByteArray(maxBodyBytes), contentType, size, maxBodyBytes)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun NSData.toByteArray(max: Long): ByteArray {
        val out = ByteArray(minOf(length.toLong(), max).toInt())
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, out.size.convert()) }
        return out
    }
}
