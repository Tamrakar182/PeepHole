package np.com.manjultamrakar.peephole.transport.hub

import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec

internal class HubApp(
    val serial: String,
    val deviceName: String,
    val processName: String,
    private val hello: String,
    private val sendToApp: (String) -> Unit,
    val disconnect: () -> Unit,
) {
    private class Request(val tool: Outbox, val id: Any?)

    private val lock = Any()
    private val recent = ArrayDeque<String>()
    private var recentChars = 0L
    private val tools = LinkedHashMap<Outbox, () -> Unit>()

    private val requests = HashMap<Long, Request>()
    private var lastRequest = 0L
    private var throttledBy: Outbox? = null

    fun attach(tool: Outbox, closeTool: () -> Unit) = synchronized(lock) {
        tools[tool] = closeTool
        tool.send(hello)
        recent.forEach(tool::send)
    }

    fun detach(tool: Outbox) {
        val throttled = synchronized(lock) {
            tools.remove(tool)
            requests.values.removeIf { it.tool === tool }
            (throttledBy === tool).also { if (it) throttledBy = null }
        }
        if (throttled) sendToApp(ThrottleCodec.encode(Throttle.NONE))
    }

    fun closeTools() = synchronized(lock) { tools.values.toList() }.forEach { it() }

    fun onAppLine(line: String) {
        val message = Json.parseOrNull(line) as? Map<*, *> ?: return
        if (message["t"] == DbCodec.RESULT_TYPE) {
            val request = synchronized(lock) { requests.remove((message["id"] as? Number)?.toLong()) } ?: return
            request.tool.send(Json.stringify(message + ("id" to request.id)))
            return
        }
        synchronized(lock) {
            recent.addLast(line)
            recentChars += line.length
            while (recent.size > MAX_EVENTS || (recentChars > MAX_CHARS && recent.size > 1)) recentChars -= recent.removeFirst().length
            tools.keys.forEach { it.send(line) }
        }
    }

    fun onToolLine(tool: Outbox, line: String) {
        val message = Json.parseOrNull(line) as? Map<*, *> ?: return
        if (message["t"] == ThrottleCodec.TYPE) {
            synchronized(lock) { throttledBy = tool }
            return sendToApp(line)
        }
        if (message["t"] != DbCodec.REQUEST_TYPE) return
        val id = synchronized(lock) { (++lastRequest).also { requests[it] = Request(tool, message["id"]) } }
        sendToApp(Json.stringify(message + ("id" to id)))
    }

    private companion object {
        const val MAX_EVENTS = 1000
        const val MAX_CHARS = 64L * 1024 * 1024
    }
}
