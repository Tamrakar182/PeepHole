package np.com.manjultamrakar.peephole.protocol

const val PROTOCOL_VERSION = 1

const val SOCKET_PREFIX = "peephole_"

data class Header(val name: String, val value: String)

/** A captured body. [text] and [base64] are both null when it was omitted; see [omittedReason]. */
data class Body(
    val text: String? = null,
    val base64: String? = null,
    val contentType: String? = null,
    /** Full size in bytes, or -1 when unknown. */
    val size: Long = -1,
    /** True when only the start was captured. */
    val truncated: Boolean = false,
    val omittedReason: String? = null,
) {
    val isBinary: Boolean get() = base64 != null
}

enum class GraphQLOperationType { QUERY, MUTATION, SUBSCRIPTION, UNKNOWN }

data class GraphQLInfo(
    val operationName: String?,
    val operationType: GraphQLOperationType,
    val query: String?,
    val variables: String?,
    val persisted: Boolean = false,
)

enum class ClientLibrary { OKHTTP, KTOR, URLSESSION, FETCH, XHR, WEBSOCKET, DART, OTHER }

data class DeviceInfo(
    val id: String,
    val name: String,
    val key: String? = null,
)

enum class Direction { SENT, RECEIVED }

enum class FrameType { TEXT, BINARY, PING, PONG, CLOSE }

sealed class InspectorEvent {
    abstract val timestamp: Long

    data class Hello(
        override val timestamp: Long,
        val protocolVersion: Int,
        val packageName: String,
        val processName: String,
        val appName: String?,
        val pid: Int,
        val libraryVersion: String,
        val features: List<String> = emptyList(),
        val device: DeviceInfo? = null,
    ) : InspectorEvent()

    data class HttpRequest(
        val id: String,
        override val timestamp: Long,
        val method: String,
        val url: String,
        val headers: List<Header>,
        val body: Body?,
        val graphql: GraphQLInfo?,
        val client: ClientLibrary,
    ) : InspectorEvent()

    data class HttpResponse(
        val id: String,
        override val timestamp: Long,
        val code: Int,
        val message: String,
        val protocol: String?,
        val headers: List<Header>,
        val body: Body?,
        val durationMs: Long,
    ) : InspectorEvent()

    data class HttpFailure(
        val id: String,
        override val timestamp: Long,
        val error: String,
        val durationMs: Long,
    ) : InspectorEvent()

    data class WsConnect(
        val id: String,
        override val timestamp: Long,
        val url: String,
        val headers: List<Header>,
        val client: ClientLibrary,
    ) : InspectorEvent()

    data class WsOpen(
        val id: String,
        override val timestamp: Long,
        val code: Int,
        val headers: List<Header>,
    ) : InspectorEvent()

    data class WsFrame(
        val id: String,
        override val timestamp: Long,
        val direction: Direction,
        val frameType: FrameType,
        val payload: Body,
        val label: String? = null,
        val graphql: GraphQLInfo? = null,
    ) : InspectorEvent()

    data class WsClosing(
        val id: String,
        override val timestamp: Long,
        val code: Int,
        val reason: String,
        val initiatedBy: Direction,
    ) : InspectorEvent()

    data class WsClosed(
        val id: String,
        override val timestamp: Long,
        val code: Int,
        val reason: String,
    ) : InspectorEvent()

    data class WsFailure(
        val id: String,
        override val timestamp: Long,
        val error: String,
        val responseCode: Int?,
    ) : InspectorEvent()
}

data class Envelope(val seq: Long, val event: InspectorEvent)
