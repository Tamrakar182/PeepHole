package np.com.manjultamrakar.peephole.engine.model

import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.protocol.InspectorEvent

enum class StatusFilter(val label: String) {
    ALL("All statuses"), SUCCESS("2xx"), REDIRECT("3xx"), CLIENT("4xx"), SERVER("5xx"), ERRORS("Errors (4xx, 5xx, failed)"), PENDING("Pending / live");

    override fun toString() = label
}

data class EntryFilter(
    val query: String = "",
    val kinds: Set<EntryKind> = EntryKind.entries.toSet(),
    val status: StatusFilter = StatusFilter.ALL,
) {
    private val needle = query.trim().lowercase()

    fun matches(e: NetworkEntry): Boolean {
        if (e.kind !in kinds && !(e is WsEntry && EntryKind.GRAPHQL in kinds && e.isGraphQL)) return false
        return matchesStatus(e) && (needle.isEmpty() || matchesQuery(e))
    }

    private fun matchesStatus(e: NetworkEntry): Boolean {
        val code = (e as? HttpEntry)?.response?.code
        val failed = (e as? HttpEntry)?.failure != null || (e as? WsEntry)?.failure != null
        return when (status) {
            StatusFilter.SUCCESS -> code in 200..299
            StatusFilter.REDIRECT -> code in 300..399
            StatusFilter.CLIENT -> code in 400..499
            StatusFilter.SERVER -> code in 500..599
            StatusFilter.ERRORS -> failed || (code != null && code >= 400)
            StatusFilter.PENDING -> (e is HttpEntry && e.isPending) || (e is WsEntry && e.isActive)
            StatusFilter.ALL -> true
        }
    }

    private fun matchesQuery(e: NetworkEntry): Boolean {
        fun String?.has() = this != null && contains(needle, ignoreCase = true)
        if (e.url.has() || EntryText.methodLabel(e).has() || EntryText.status(e).has()) return true
        val bodies = needle.length >= 3
        return when (e) {
            is HttpEntry -> e.request?.graphql?.operationName.has() || (bodies && (e.request?.body?.text.has() || e.response?.body?.text.has()))
            is WsEntry -> bodies && e.messages.any { it is InspectorEvent.WsFrame && (it.payload.text.has() || it.label.has()) }
        }
    }
}
