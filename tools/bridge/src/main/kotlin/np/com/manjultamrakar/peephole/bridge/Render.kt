package np.com.manjultamrakar.peephole.bridge

import np.com.manjultamrakar.peephole.engine.format.BodyText
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.GraphQLInfo
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.InspectorEvent

internal object Render {
    private const val PREVIEW_LENGTH = 300

    fun summary(e: NetworkEntry): Map<String, Any?> = mapOf(
        "id" to e.id,
        "kind" to e.kind.name,
        "tone" to tone(e),
        "startTime" to e.startTime,
        "time" to EntryText.time(e.startTime),
        "type" to EntryText.typeLabel(e),
        "method" to EntryText.methodLabel(e),
        "status" to EntryText.status(e),
        "statusOrder" to EntryText.statusSortKey(e),
        "path" to EntryText.pathLabel(e),
        "host" to e.host,
        "duration" to EntryText.durationLabel(e),
        "durationOrder" to if (e is WsEntry && e.isActive) Int.MAX_VALUE else EntryText.durationSortKey(e),
        "size" to EntryText.sizeLabel(e),
        "sizeOrder" to EntryText.sizeSortKey(e),
    )

    private fun tone(e: NetworkEntry): String? = when (e) {
        is HttpEntry -> if (e.failure != null) "error" else when (e.response?.code) {
            in 200..299 -> "success"
            in 300..399 -> "redirect"
            in 400..499 -> "warning"
            in 500..599 -> "error"
            else -> null
        }
        is WsEntry -> when {
            e.failure != null -> "error"
            e.isActive && e.open != null -> "success"
            else -> null
        }
    }

    fun details(e: NetworkEntry): Map<String, Any?> = summary(e) + mapOf("url" to e.url) + when (e) {
        is HttpEntry -> http(e)
        is WsEntry -> socket(e)
    }

    private fun http(e: HttpEntry): Map<String, Any?> {
        val request = e.request
        val response = e.response
        return mapOf(
            "overview" to listOfNotNull(
                pair("URL", e.url),
                pair("Method", request?.method),
                pair("Status", if (e.failure != null) "Failed" else response?.let { "${it.code} ${it.message}".trim() } ?: "Pending…"),
                pair("Error", e.failure?.error),
                pair("Protocol", response?.protocol),
                pair("Client", EntryText.clientName(request?.client)),
                pair("Started", EntryText.dateTime(e.startTime)),
                pair("Duration", e.durationMs?.let(EntryText::duration)),
                pair("Request size", request?.body?.let { EntryText.size(it.size) }),
                pair("Response size", response?.body?.let { EntryText.size(it.size) + if (it.truncated) " (only the start was captured)" else "" }),
                pair("GraphQL operation", request?.graphql?.let { operation(it, "(anonymous)") }),
            ),
            "request" to request?.let { mapOf("headers" to headers(it.headers), "body" to body(it.body, "No request body")) },
            "response" to response?.let { mapOf("headers" to headers(it.headers), "body" to body(it.body, "No response body")) },
            "failure" to e.failure?.error,
            "graphql" to request?.graphql?.let {
                mapOf(
                    "query" to text(
                        it.query ?: "Persisted query: the client sent only a hash, not the query document.",
                        operation(it, ""), extension = if (it.query != null) "graphql" else null,
                    ),
                    "variables" to text(it.variables ?: "{}", "Variables", "application/json"),
                )
            },
        )
    }

    private fun operation(info: GraphQLInfo, anonymous: String) = "${info.operationType.name.lowercase()} ${info.operationName ?: anonymous}".trim()

    private fun socket(e: WsEntry): Map<String, Any?> = mapOf(
        "overview" to listOfNotNull(
            pair("URL", e.url),
            pair("Status", EntryText.status(e)),
            pair("Handshake", e.open?.let { "HTTP ${it.code}" }),
            pair("Close", e.closed?.let { "${it.code} ${it.reason}".trim() }),
            pair("Error", e.failure?.error),
            pair("Client", EntryText.clientName(e.connect?.client)),
            pair("Started", EntryText.dateTime(e.startTime)),
            pair("Duration", EntryText.durationLabel(e)),
            pair("Messages", "${e.sentCount} sent · ${e.receivedCount} received"),
            pair("Note", "Older messages were dropped to save memory".takeIf { e.droppedMessages > 0 }),
        ),
        "handshake" to mapOf("request" to headers(e.connect?.headers), "response" to headers(e.open?.headers)),
    )

    fun messages(e: WsEntry, from: Int): Map<String, Any?> {
        val first = e.droppedMessages
        val skipped = (from - first).coerceIn(0, e.messages.size)
        return mapOf(
            "first" to first,
            "messages" to e.messages.drop(skipped).mapIndexed { i, m ->
                val frame = m as? InspectorEvent.WsFrame
                mapOf(
                    "index" to first + skipped + i,
                    "time" to EntryText.time(m.timestamp),
                    "direction" to frame?.direction?.name,
                    "label" to frame?.label,
                    "text" to describe(m),
                    "size" to frame?.let { EntryText.size(it.payload.size) },
                )
            },
        )
    }

    fun message(e: WsEntry, index: Int): Map<String, Any?> {
        val message = e.messages.getOrNull(index - e.droppedMessages) ?: throw IllegalArgumentException("This message is no longer kept")
        return if (message is InspectorEvent.WsFrame) body(message.payload, "Empty message") else text(describe(message))
    }

    private fun describe(m: InspectorEvent): String = when (m) {
        is InspectorEvent.WsFrame -> m.payload.text?.take(PREVIEW_LENGTH)?.replace('\n', ' ') ?: m.payload.omittedReason ?: "Binary message"
        is InspectorEvent.WsClosing -> "Closing ${m.code} ${m.reason}".trim()
        is InspectorEvent.WsClosed -> "Closed ${m.code} ${m.reason}".trim()
        is InspectorEvent.WsFailure -> "Failed: ${m.error}"
        else -> ""
    }

    private fun body(body: Body?, emptyText: String): Map<String, Any?> {
        val description = BodyText.describe(body, emptyText)
        return text(description.text, description.meta, description.contentType)
    }

    fun text(text: String, meta: String? = null, contentType: String? = null, extension: String? = null, verbatim: Boolean = false): Map<String, Any?> {
        val formatted = BodyText.format(text, contentType, extension, verbatim = verbatim)
        return mapOf(
            "text" to formatted.text,
            "language" to formatted.extension,
            "meta" to listOfNotNull(meta?.ifEmpty { null }, formatted.note).joinToString(" · "),
            "folds" to foldedLines(formatted),
        )
    }

    private fun foldedLines(formatted: BodyText.Formatted): List<List<Int>> {
        val folds = formatted.folds()
        if (folds.isEmpty()) return emptyList()
        val starts = formatted.text.indices.filter { it == 0 || formatted.text[it - 1] == '\n' }
        fun lineAt(offset: Int) = starts.binarySearch(offset).let { if (it < 0) -it - 2 else it }
        return folds.associate { lineAt(it.start) to lineAt(it.end - 1) }.map { listOf(it.key, it.value) }
    }

    private fun headers(headers: List<Header>?) = headers.orEmpty().map { listOf(it.name, it.value) }

    private fun pair(name: String, value: String?) = value?.let { listOf(name, it) }
}
