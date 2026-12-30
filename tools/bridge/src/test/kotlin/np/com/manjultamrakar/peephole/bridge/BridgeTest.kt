package np.com.manjultamrakar.peephole.bridge

import np.com.manjultamrakar.peephole.engine.connection.AppLink
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Json
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.transport.hub.HubSettings
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val BIG_ID = 9_007_199_254_740_993L

class BridgeTest {
    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    @get:Rule
    val folder = TemporaryFolder()

    private val changes = CopyOnWriteArrayList<DbRequest>()
    private val appServer = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private lateinit var app: Socket
    private var seq = 0L

    private val transport = object : Transport {
        override fun poll() = DeviceSnapshot(listOf(DeviceState("phone", "Phone", true, listOf("com.example"))))
        override fun open(serial: String, processName: String): AppLink {
            val socket = Socket(appServer.inetAddress, appServer.localPort)
            return object : AppLink {
                override val input = socket.getInputStream()
                override val output = socket.getOutputStream()
                override fun close() = socket.close()
            }
        }
    }
    private val toBridge = PipedOutputStream()
    private val fromBridge = PipedInputStream(1 shl 20)
    private val lines = fromBridge.bufferedReader()
    private val events = ArrayList<Map<*, *>>()

    init {
        thread(isDaemon = true) { serveApp(appServer.accept()) }
    }

    private fun start() {
        val input = PipedInputStream(toBridge)
        val output = PipedOutputStream(fromBridge)
        val settings = HubSettings(folder.root)
        thread(isDaemon = true) { Bridge(listOf(transport), settings, output).use { it.run(input) } }
        waitFor("status") { it["state"] == "CONNECTED" }
    }

    @After
    fun close() {
        toBridge.close()
        appServer.close()
    }

    private fun serveApp(socket: Socket) {
        app = socket
        say(InspectorEvent.Hello(1, PROTOCOL_VERSION, "com.example", "com.example", "Example", 7, "0.4.0", listOf(FEATURE_DATABASE)))
        call("a", "https://x.dev/users", 200, "{\"users\":[{\"id\":1}]}")
        call("b", "https://x.dev/login", 401, "{}")
        say(InspectorEvent.WsConnect("w", 5, "wss://x.dev/live", emptyList(), ClientLibrary.KTOR))
        for (text in listOf("one", "two")) say(InspectorEvent.WsFrame("w", 6, Direction.RECEIVED, FrameType.TEXT, Body(text = text, size = 3)))
        socket.getInputStream().bufferedReader().forEachLine { line ->
            val (id, request) = DbCodec.decodeRequest(line) ?: return@forEachLine
            write(DbCodec.encodeResult(id, answer(request!!)))
        }
    }

    private fun answer(request: DbRequest): DbResult = when (request) {
        DbRequest.ListDatabases -> DbResult.Databases(listOf(DbInfo("app.db", "SQLite", size = 2048)))
        is DbRequest.ListTables -> DbResult.Tables(
            listOf(DbTable("users", false, listOf(DbColumn("id", "INTEGER", notNull = true, primaryKey = 1), DbColumn("name", "TEXT")), null)),
        )
        is DbRequest.Rows -> DbResult.Rows(
            listOf(DbRow(listOf(DbValue.Integer(BIG_ID)), listOf(DbValue.Integer(BIG_ID), DbValue.Text("An", truncated = true)))), 1,
        )
        is DbRequest.Cell -> DbResult.Cell(DbValue.Text("Anna"))
        is DbRequest.Execute -> DbResult.Error("no such table")
        else -> DbResult.Changed(1).also { changes += request }
    }

    private fun call(id: String, url: String, code: Int, body: String) {
        say(InspectorEvent.HttpRequest(id, 1, "GET", url, emptyList(), null, null, ClientLibrary.OKHTTP))
        say(InspectorEvent.HttpResponse(id, 2, code, "", "h2", emptyList(), Body(text = body, contentType = "application/json", size = body.length.toLong()), 12))
    }

    private fun say(event: InspectorEvent) = write(EventCodec.encode(Envelope(seq++, event)))
    private fun write(line: String) = synchronized(appServer) { app.getOutputStream().write((line + "\n").toByteArray()) }

    private fun receive() = Json.parse(lines.readLine()) as Map<*, *>

    private fun waitFor(event: String, condition: (Map<*, *>) -> Boolean): Map<*, *> {
        while (true) {
            val message = events.removeFirstOrNull() ?: receive()
            if (message["event"] == event && condition(message)) return message
        }
    }

    private fun reply(method: String, vararg params: Pair<String, Any?>): Map<*, *> {
        toBridge.write((Json.stringify(mapOf("id" to 1, "method" to method, "params" to mapOf(*params))) + "\n").toByteArray())
        toBridge.flush()
        while (true) {
            val message = receive()
            if ("id" in message) return message
            events += message
        }
    }

    private fun ask(method: String, vararg params: Pair<String, Any?>): Any? = reply(method, *params).also { assertNull(it["error"]) }["result"]

    private fun Any?.at(key: String) = (this as Map<*, *>)[key]
    private fun Any?.ids() = (at("entries") as List<*>).map { it.at("id") }
    private fun waitForCalls() = waitFor("entries") { it["total"] == 3L }
    private fun filter(query: String, status: String = "ALL") =
        ask("filter", "query" to query, "kinds" to listOf("REST", "GRAPHQL", "WEBSOCKET"), "status" to status)

    @Test
    fun showsCallsAndFormatsBodies() {
        start()
        waitForCalls()
        val details = ask("details", "id" to "a")
        val body = details.at("response").at("body")
        assertEquals("json", body.at("language"))
        assertTrue((body.at("text") as String).lines().size > 3)
        assertEquals(listOf(0L, (body.at("text") as String).lines().size - 1L), (body.at("folds") as List<*>).first { it == listOf(0L, (it as List<*>)[1]) })
        assertEquals("https://x.dev/users", ask("copy", "id" to "a", "what" to "url"))
        assertEquals("This call is no longer kept", reply("details", "id" to "gone")["error"])
        assertEquals("Unknown method nope", reply("nope")["error"])
    }

    @Test
    fun filtersOldAndNewCalls() {
        start()
        waitForCalls()
        filter("", "ERRORS")
        assertEquals(listOf("b"), waitFor("entries") { it["reset"] == true && it.ids().size == 1 }.ids())
        call("c", "https://x.dev/ok", 200, "")
        call("d", "https://x.dev/broken", 500, "")
        assertEquals(listOf("d"), waitFor("entries") { "d" in it.ids() }.ids())
        assertEquals(1, (Json.parse(ask("har").toString().also { assertTrue("broken" in it) }).at("log").at("entries") as List<*>).count { "broken" in it.toString() })
    }

    @Test
    fun readsNewMessagesOnly() {
        start()
        waitForCalls()
        val messages = ask("messages", "id" to "w", "from" to 1).at("messages") as List<*>
        assertEquals(listOf("two"), messages.map { it.at("text") })
        assertEquals("one", ask("message", "id" to "w", "index" to 0).at("text"))
    }

    @Test
    fun copiesMessages() {
        start()
        waitForCalls()
        assertEquals("two", ask("copyMessages", "id" to "w", "indexes" to listOf(1)))
        val all = ask("copyMessages", "id" to "w") as String
        assertTrue("one" in all && "two" in all)
        assertEquals("These messages are no longer kept", reply("copyMessages", "id" to "w", "indexes" to listOf(9))["error"])
    }

    @Test
    fun changesTheSpeed() {
        start()
        ask("speed", "speed" to "SLOW_3G")
        val status = waitFor("status") { it["speed"] == "SLOW_3G" }
        assertEquals(false, status["throttling"])
        assertTrue((status["speeds"] as List<*>).any { it.at("value") == "OFFLINE" })
    }

    @Test
    fun editsRowsWithoutLosingPrecision() {
        start()
        assertEquals("2.0 KB", (ask("databases") as List<*>).single().at("size"))
        ask("tables", "database" to "app.db")
        val rows = ask("rows", "database" to "app.db", "table" to "users", "offset" to 0, "descending" to false)
        assertEquals(listOf(listOf("$BIG_ID", "An")), rows.at("rows"))
        val cell = arrayOf("grid" to rows.at("grid"), "row" to 0, "column" to 1)
        assertEquals("Anna", ask("cell", *cell).at("text"))
        ask("update", *cell, "text" to "Bob")
        ask("update", *cell, "text" to null)
        ask("deleteRow", *cell)
        val key = listOf(DbValue.Integer(BIG_ID))
        assertEquals(
            listOf(
                DbRequest.Update("app.db", "users", key, "name", DbValue.Text("Bob")),
                DbRequest.Update("app.db", "users", key, "name", DbValue.Null),
                DbRequest.Delete("app.db", "users", listOf(key)),
            ),
            changes.toList(),
        )
        assertEquals("no such table", reply("sql", "database" to "app.db", "sql" to "SELECT")["error"])
    }

    @Test
    fun remembersWifiSetting() {
        start()
        assertEquals(false, ask("wifi"))
        assertEquals(true, ask("wifi", "enabled" to true))
        assertTrue(HubSettings(folder.root).wifiEnabled)
    }
}
