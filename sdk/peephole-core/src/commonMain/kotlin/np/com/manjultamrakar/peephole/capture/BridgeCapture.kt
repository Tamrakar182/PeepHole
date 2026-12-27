package np.com.manjultamrakar.peephole.capture

import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.PeepholeConfig
import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.InspectorEvent.HttpRequest
import np.com.manjultamrakar.peephole.protocol.InspectorEvent.HttpResponse
import np.com.manjultamrakar.peephole.protocol.InspectorEvent.WsConnect
import np.com.manjultamrakar.peephole.protocol.InspectorEvent.WsFrame
import np.com.manjultamrakar.peephole.protocol.InspectorEvent.WsOpen
import np.com.manjultamrakar.peephole.protocol.Json

/** Used by libraries in other languages. Not for direct use. */
object BridgeCapture {
    fun emit(line: String) {
        if (Peephole.isEnabled) EventCodec.decode(line)?.let { Peephole.emit(complete(it.event)) }
    }

    fun config(options: String): PeepholeConfig {
        val map = Json.parseOrNull(options) as? Map<*, *> ?: return Peephole.config
        return Peephole.config.copy(
            maxBodyBytes = (map["maxBodyBytes"] as? Number)?.toLong() ?: Peephole.config.maxBodyBytes,
            redactHeaders = (map["redactHeaders"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: Peephole.config.redactHeaders,
        )
    }

    private fun complete(event: InspectorEvent): InspectorEvent = when (event) {
        is HttpRequest -> {
            val body = body(event.body, event.headers, Peephole.config.maxBodyBytes)
            event.copy(
                headers = redacted(event.headers),
                body = body,
                graphql = GraphQLDetector.detect(event.method, event.url, event.headers, body?.contentType, body?.text),
            )
        }
        is HttpResponse -> event.copy(headers = redacted(event.headers), body = body(event.body, event.headers, Peephole.config.maxBodyBytes))
        is WsConnect -> event.copy(headers = redacted(event.headers))
        is WsOpen -> event.copy(headers = redacted(event.headers))
        is WsFrame -> {
            val payload = body(event.payload, emptyList(), Peephole.config.maxFrameBytes) ?: event.payload
            val (label, graphql) = payload.text?.takeIf { event.frameType == FrameType.TEXT }?.let(GraphQLDetector::describeWsMessage) ?: (null to null)
            event.copy(payload = payload, label = label, graphql = graphql)
        }
        else -> event
    }

    private fun redacted(headers: List<Header>) = BodyCapture.headers(headers.map { it.name to it.value })

    private fun body(raw: Body?, headers: List<Header>, max: Long): Body? {
        val contentType = raw?.contentType ?: headers.valueOf("Content-Type")
        val base64 = raw?.base64 ?: return raw?.copy(contentType = contentType)
        return BodyCapture.fromBytes(Base64Codec.decode(base64), contentType, raw.size, max, headers.valueOf("Content-Encoding"))
    }

    private fun List<Header>.valueOf(name: String) = firstOrNull { it.name.equals(name, ignoreCase = true) }?.value
}
