package np.com.manjultamrakar.peephole.mcp

import np.com.manjultamrakar.peephole.engine.TOOLS_VERSION
import np.com.manjultamrakar.peephole.protocol.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

internal class McpServer(private val tools: Tools) {
    private val threads = Executors.newCachedThreadPool { Thread(it, "Peephole MCP call").apply { isDaemon = true } }
    private val running = ConcurrentHashMap<Any, Future<*>>()
    private lateinit var output: OutputStream

    fun run(input: InputStream, output: OutputStream) {
        this.output = output
        input.bufferedReader().forEachLine { line -> if (line.isNotBlank()) receive(line) }
        threads.shutdownNow()
    }

    private fun receive(line: String) {
        val message = Json.parseOrNull(line) as? Map<*, *> ?: return error(null, PARSE_ERROR, "Expected a JSON-RPC message")
        val id = message["id"]
        val method = message["method"] as? String ?: return if (id != null && "result" !in message && "error" !in message) {
            error(id, INVALID_REQUEST, "No method")
        } else Unit
        val params = message["params"] as? Map<*, *> ?: emptyMap<Any, Any>()
        if (id == null) {
            if (method == "notifications/cancelled") params["requestId"]?.let { running.remove(it) }?.cancel(true)
            return
        }
        when (method) {
            "initialize" -> result(id, initialize(params))
            "ping" -> result(id, emptyMap<String, Any>())
            "tools/list" -> result(id, mapOf("tools" to tools.list.map(Tool::describe)))
            "tools/call" -> call(id, params)
            else -> error(id, METHOD_NOT_FOUND, "Unknown method $method")
        }
    }

    private fun initialize(params: Map<*, *>) = mapOf(
        "protocolVersion" to (params["protocolVersion"].takeIf { it in VERSIONS } ?: VERSIONS.first()),
        "capabilities" to mapOf("tools" to emptyMap<String, Any>()),
        "serverInfo" to mapOf("name" to "peephole", "title" to "Peephole", "version" to TOOLS_VERSION),
        "instructions" to Tools.INSTRUCTIONS,
    )

    private fun call(id: Any, params: Map<*, *>) {
        val tool = tools.list.firstOrNull { it.name == params["name"] } ?: return error(id, INVALID_PARAMS, "Unknown tool ${params["name"]}")
        val task = FutureTask {
            val (text, failed) = try {
                Json.stringify(tool.run(Arguments(params["arguments"] as? Map<*, *> ?: emptyMap<Any, Any>()))) to false
            } catch (_: InterruptedException) {
                return@FutureTask
            } catch (e: Exception) {
                (e.message ?: e.toString()) to true
            }
            if (running.remove(id) != null) {
                result(id, mapOf("content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to failed))
            }
        }
        running[id] = task
        threads.execute(task)
    }

    private fun result(id: Any, result: Any) = send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))

    private fun error(id: Any?, code: Int, message: String) =
        send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to code, "message" to message)))

    private fun send(message: Map<String, Any?>) = synchronized(this) {
        output.write((Json.stringify(message) + "\n").toByteArray())
        output.flush()
    }

    private companion object {
        val VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")
        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
    }
}
