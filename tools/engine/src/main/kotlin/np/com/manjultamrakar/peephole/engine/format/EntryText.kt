package np.com.manjultamrakar.peephole.engine.format

import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EntryText {
    private val timeFormat = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT) }
    private val dateTimeFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT) }

    fun time(ms: Long): String = if (ms <= 0) "" else timeFormat.get().format(Date(ms))
    fun dateTime(ms: Long): String = if (ms <= 0) "" else dateTimeFormat.get().format(Date(ms))

    fun size(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    }

    fun duration(ms: Long?): String = when {
        ms == null -> ""
        ms < 1000 -> "$ms ms"
        else -> String.format(Locale.ROOT, "%.2f s", ms / 1000.0)
    }

    fun clientName(c: ClientLibrary?): String = when (c) {
        ClientLibrary.OKHTTP -> "OkHttp"
        ClientLibrary.KTOR -> "Ktor"
        ClientLibrary.URLSESSION -> "URLSession"
        ClientLibrary.FETCH -> "fetch"
        ClientLibrary.XHR -> "XMLHttpRequest"
        ClientLibrary.WEBSOCKET -> "WebSocket"
        ClientLibrary.DART -> "dart:io"
        else -> "Unknown"
    }

    fun typeLabel(e: NetworkEntry): String = when (e) {
        is WsEntry -> if (e.isGraphQL) "GraphQL WS" else "WS"
        is HttpEntry -> e.kind.label
    }

    fun methodLabel(e: NetworkEntry): String = when (e) {
        is HttpEntry -> e.request?.graphql?.let { it.operationType.name.lowercase() } ?: e.request?.method ?: ""
        is WsEntry -> "WS"
    }

    fun pathLabel(e: NetworkEntry): String = when (e) {
        is HttpEntry -> e.request?.graphql?.operationName?.let { "$it  ${e.path}" } ?: e.path
        is WsEntry -> e.path
    }

    fun status(e: NetworkEntry): String = when (e) {
        is HttpEntry -> when {
            e.failure != null -> "Failed"
            else -> e.response?.code?.toString() ?: "…"
        }
        is WsEntry -> when {
            e.failure != null -> "Failed"
            e.closed != null -> "Closed ${e.closed!!.code}"
            e.closing != null -> "Closing"
            e.open != null -> "Open"
            else -> "Connecting"
        }
    }

    fun statusSortKey(e: NetworkEntry): Int = when (e) {
        is HttpEntry -> when {
            e.failure != null -> 1000
            e.response == null -> -1
            else -> e.response!!.code
        }
        is WsEntry -> if (e.failure != null) 1000 else 101
    }

    fun sizeLabel(e: NetworkEntry): String = when (e) {
        is HttpEntry -> e.response?.body?.size?.takeIf { it >= 0 }?.let { size(it) } ?: ""
        is WsEntry -> "${e.sentCount + e.receivedCount} msgs"
    }

    fun sizeSortKey(e: NetworkEntry): Long = when (e) {
        is HttpEntry -> e.response?.body?.size ?: -1
        is WsEntry -> (e.sentCount + e.receivedCount).toLong()
    }

    fun durationLabel(e: NetworkEntry): String = when (e) {
        is HttpEntry -> duration(e.durationMs)
        is WsEntry -> if (e.isActive) (if (e.open != null) "live" else "") else {
            val end = e.closed?.timestamp ?: e.failure?.timestamp ?: 0
            if (end > 0 && e.startTime > 0) duration(end - e.startTime) else ""
        }
    }

    fun durationSortKey(e: NetworkEntry): Long = when (e) {
        is HttpEntry -> e.durationMs ?: -1
        is WsEntry -> if (e.isActive) Long.MAX_VALUE else ((e.closed?.timestamp ?: e.failure?.timestamp ?: 0) - e.startTime)
    }
}
