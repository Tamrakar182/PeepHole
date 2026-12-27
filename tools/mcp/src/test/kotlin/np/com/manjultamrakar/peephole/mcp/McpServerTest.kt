package np.com.manjultamrakar.peephole.mcp

import np.com.manjultamrakar.peephole.engine.connection.AppLink
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import org.junit.After
import org.junit.Rule
import org.junit.rules.Timeout
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class McpServerTest {
    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val apps = CopyOnWriteArrayList(listOf("com.example"))
    private val executed = CopyOnWriteArrayList<String>()
    private val appServer = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    @Volatile
    private var appSocket: Socket? = null
    private var seq = 0L

    private var callTime = 1L

    private val transport = object : Transport {
        override fun poll() = DeviceSnapshot(listOf(DeviceState("phone", "Phone", true, apps.toList())))
        override fun open(serial: String, processName: String): AppLink {
            val socket = Socket(appServer.inetAddress, appServer.localPort)
            return object : AppLink {
                override val input = socket.getInputStream()
                override val output = socket.getOutputStream()
                override fun close() = socket.close()
            }
        }
    }
    private val inspector by lazy { AppInspector(listOf(transport), warmUpMs = 1_000) }
    private val toServer = PipedOutputStream()
    private val fromServer = PipedInputStream(1 shl 20)
    private val lines = fromServer.bufferedReader()

    init {
        thread(isDaemon = true) {
            while (true) serveApp(try { appServer.accept() } catch (_: Exception) { return@thread })
        }
    }

    private fun start(allowWrites: Boolean = false) {
        val input = PipedInputStream(toServer)
        val output = PipedOutputStream(fromServer)
        val tools = Tools(inspector, allowWrites)
        thread(isDaemon = true) { McpServer(tools).run(input, output) }
    }

    @After
    fun close() {
        inspector.close()
        appServer.close()
        toServer.close()
    }

    private fun serveApp(socket: Socket) {
        appSocket = socket
        seq = 0
        socket.say(InspectorEvent.Hello(1, PROTOCOL_VERSION, "com.example", "com.example", "Example", 7, "0.2.0", listOf(FEATURE_DATABASE)), 0)
        call("a", "https://x.dev/users", 200, "0123456789".repeat(1000))
        call("b", "https://x.dev/login", 401, "{\"error\":\"expired\"}")
        socket.say(InspectorEvent.WsConnect("w", 5, "wss://x.dev/live", emptyList(), ClientLibrary.KTOR), ++seq)
        socket.say(InspectorEvent.WsFrame("w", 6, Direction.RECEIVED, FrameType.TEXT, Body(text = "tick", size = 4)), ++seq)
        thread(isDaemon = true) {
            socket.getInputStream().bufferedReader().forEachLine { line ->
                val (id, request) = DbCodec.decodeRequest(line) ?: return@forEachLine
                val sql = (request as DbRequest.Execute).sql
                executed += sql
                val rows = listOf(DbRow(emptyList(), listOf(DbValue.Integer(1), DbValue.Null)))
                socket.write(DbCodec.encodeResult(id, DbResult.Executed(listOf("id", "name"), rows, false, 1, 0, 2, modified = !sql.startsWith("SELECT"))))
            }
        }
    }

    private fun call(id: String, url: String, code: Int, body: String) = appSocket!!.run {
        say(InspectorEvent.HttpRequest(id, callTime, "GET", url, listOf(Header("Accept", "*/*")), null, null, ClientLibrary.OKHTTP), ++seq)
        say(InspectorEvent.HttpResponse(id, 2, code, "", "h2", emptyList(), Body(text = body, contentType = "application/json", size = body.length.toLong()), 12), ++seq)
    }

    private fun Socket.say(event: InspectorEvent, seq: Long) = write(EventCodec.encode(Envelope(seq, event)))
    private fun Socket.write(line: String) = synchronized(this) { getOutputStream().write((line + "\n").toByteArray()) }

    private fun send(message: Map<String, Any?>) = toServer.run {
        write((Json.stringify(mapOf("jsonrpc" to "2.0") + message) + "\n").toByteArray())
        flush()
    }

    private fun receive() = Json.parse(lines.readLine()) as Map<*, *>

    private fun ask(method: String, params: Map<String, Any?> = emptyMap()): Map<*, *> {
        send(mapOf("id" to 1, "method" to method, "params" to params))
        return receive()
    }

    private fun tool(name: String, vararg arguments: Pair<String, Any?>) = outcome(ask("tools/call", mapOf("name" to name, "arguments" to mapOf(*arguments))))

    private fun outcome(reply: Map<*, *>): Any? {
        val result = reply["result"] as Map<*, *>
        val text = ((result["content"] as List<*>).single() as Map<*, *>)["text"] as String
        return if (result["isError"] == true) text else Json.parse(text)
    }

    private fun Any?.at(key: String) = (this as Map<*, *>)[key]
    private fun Any?.ids() = (at("requests") as List<*>).map { it.at("id") }

    @Test
    fun negotiatesAndListsTools() {
        start()
        val hello = ask("initialize", mapOf("protocolVersion" to "2025-06-18"))["result"]
        assertEquals("2025-06-18", hello.at("protocolVersion"))
        assertEquals("2025-11-25", ask("initialize", mapOf("protocolVersion" to "1999-01-01"))["result"].at("protocolVersion"))
        send(mapOf("method" to "notifications/initialized"))
        val names = (ask("tools/list")["result"].at("tools") as List<*>).map { it.at("name") }
        assertTrue("list_requests" in names)
        assertFalse("execute_sql" in names)
        assertEquals(-32601L, ask("resources/list")["error"].at("code"))
        assertEquals(-32602L, ask("tools/call", mapOf("name" to "execute_sql"))["error"].at("code"))
    }

    @Test
    fun listsAndReadsCallsMadeEarlier() {
        start()
        assertEquals(listOf("a", "b", "w"), tool("list_requests").ids())
        assertEquals(listOf("b"), tool("list_requests", "status" to "error").ids())
        assertEquals(listOf("w"), tool("list_requests", "type" to "websocket").ids())
        assertEquals(listOf("b", "w"), tool("list_requests", "after_id" to "a").ids())
        assertEquals(listOf("w"), tool("list_requests", "limit" to 1).ids())
        assertEquals("\"status\" must be one of error, 2xx, 3xx, 4xx, 5xx, pending", tool("list_requests", "status" to "bad"))

        val body = tool("get_request", "id" to "a", "body_offset" to 9_995).at("responseBody")
        assertEquals("56789", body.at("text"))
        assertEquals("characters 9995 to 10000 of 10000", body.at("shown"))
        assertTrue((tool("get_request", "id" to "b", "as_curl" to true).at("curl") as String).startsWith("curl"))
        assertTrue((tool("get_request", "id" to "zzz") as String).startsWith("No call"))

        val message = (tool("list_websocket_messages", "id" to "w").at("messages") as List<*>).single()
        assertEquals("tick", message.at("text"))
    }

    @Test
    fun waitsForTheNextCall() {
        start()
        tool("list_requests")
        send(mapOf("id" to 5, "method" to "tools/call", "params" to mapOf("name" to "wait_for_request", "arguments" to mapOf("search" to "x.dev/users"))))
        assertEquals(1L, ask("ping")["id"])
        Thread.sleep(500)
        call("c", "https://x.dev/other", 200, "")
        call("d", "https://x.dev/users/2", 200, "")
        val reply = receive()
        assertEquals(5L, reply["id"])
        assertEquals(listOf("d"), outcome(reply).ids())

        assertEquals(listOf("d"), tool("wait_for_request", "search" to "users", "after_id" to "a").ids())
        assertNotNull(tool("wait_for_request", "timeout_seconds" to 1).at("note"))

        send(mapOf("id" to 6, "method" to "tools/call", "params" to mapOf("name" to "wait_for_request")))
        send(mapOf("method" to "notifications/cancelled", "params" to mapOf("requestId" to 6)))
        assertEquals(1L, ask("ping")["id"])
    }

    @Test
    fun waitingCountsCallsMadeWhileConnecting() {
        callTime = System.currentTimeMillis() + 60_000
        start()
        assertEquals(listOf("b"), tool("wait_for_request", "status" to "error").ids())
    }

    @Test
    fun databasesAreReadOnlyByDefault() {
        start()
        assertEquals(listOf(listOf(1L, null)), tool("query_database", "database" to "app.db", "sql" to "SELECT id, name FROM users;").at("rows"))
        for (sql in listOf(
            "DELETE FROM users", "SELECT 1; DROP TABLE users", "WITH x AS (SELECT 1) DELETE FROM users", "PRAGMA user_version = 3",
            "/* SELECT */ UPDATE users SET id = 1", "ATTACH 'x' AS y", "",
        )) {
            assertTrue(tool("query_database", "database" to "app.db", "sql" to sql) is String, sql)
        }
        assertEquals(listOf("SELECT id, name FROM users;"), executed)
    }

    @Test
    fun writesWhenAllowed() {
        start(allowWrites = true)
        assertEquals(0L, tool("execute_sql", "database" to "app.db", "sql" to "DELETE FROM users").at("rowsChanged"))
        assertEquals(listOf("DELETE FROM users"), executed)
    }

    @Test
    fun asksWhichAppIsMeant() {
        apps.clear()
        start()
        assertTrue((tool("list_requests") as String).startsWith("No inspectable app"))
        apps += listOf("com.example", "com.other")
        Thread.sleep(2_500)
        assertTrue((tool("list_requests") as String).contains("phone/com.example, phone/com.other"))
        assertTrue((tool("list_requests", "app" to "nope") as String).startsWith("No app \"nope\""))
        assertEquals(3, tool("list_requests", "app" to "com.example").ids().size)
    }
}
