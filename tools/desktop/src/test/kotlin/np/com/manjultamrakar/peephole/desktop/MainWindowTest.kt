package np.com.manjultamrakar.peephole.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import np.com.manjultamrakar.peephole.engine.connection.AppLink
import np.com.manjultamrakar.peephole.engine.connection.DeviceSnapshot
import np.com.manjultamrakar.peephole.engine.connection.DeviceState
import np.com.manjultamrakar.peephole.engine.connection.Transport
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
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
import np.com.manjultamrakar.peephole.protocol.FEATURE_THROTTLING
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.GraphQLInfo
import np.com.manjultamrakar.peephole.protocol.GraphQLOperationType
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec

@OptIn(ExperimentalTestApi::class)
class MainWindowTest {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val requests = CopyOnWriteArrayList<DbRequest>()
    private val throttles = CopyOnWriteArrayList<Throttle>()
    private val approved = CopyOnWriteArrayList<String>()
    private val transport = object : Transport {
        override fun poll() = DeviceSnapshot(
            listOfNotNull(
                DeviceState("pixel", "Pixel 9 · Android 16", true, listOf("com.example.shop", "com.example.shop:sync")),
                DeviceState("pending:1", "Ana's iPhone · Shop (192.168.1.20)", false, emptyList(), needsApproval = true).takeIf { approved.isEmpty() },
            ),
        )
        override fun approve(serial: String) {
            approved += serial
        }
        override fun open(serial: String, processName: String): AppLink {
            val socket = Socket(server.inetAddress, server.localPort)
            return object : AppLink {
                override val input: InputStream = socket.getInputStream()
                override val output = socket.getOutputStream()
                override fun close() = socket.close()
            }
        }
    }
    private val state = AppState(listOf(transport), Preferences(Files.createTempDirectory("peephole").resolve("p").toFile()))

    init {
        thread(isDaemon = true) {
            while (true) serve(try { server.accept() } catch (_: Exception) { return@thread })
        }
    }

    @AfterTest
    fun close() {
        state.close()
        server.close()
    }

    private fun serve(socket: Socket) {
        var seq = 0L
        val t = 1_798_188_000_000
        fun write(line: String) = synchronized(socket) { socket.getOutputStream().write((line + "\n").toByteArray()) }
        fun say(e: InspectorEvent) = write(EventCodec.encode(Envelope(if (e is InspectorEvent.Hello) 0 else ++seq, e)))
        say(InspectorEvent.Hello(1, PROTOCOL_VERSION, "com.example.shop", "com.example.shop", "Shop", 4711, "0.2.0", listOf(FEATURE_DATABASE, FEATURE_THROTTLING)))
        fun json(text: String) = Body(text = text, contentType = "application/json", size = text.length.toLong())
        fun call(id: Int, method: String, url: String, code: Int, request: Body?, response: String, gql: GraphQLInfo? = null) {
            say(InspectorEvent.HttpRequest("$id", t + id * 730, method, url, listOf(Header("Accept", "application/json"), Header("Authorization", "██")), request, gql, ClientLibrary.OKHTTP))
            say(InspectorEvent.HttpResponse("$id", t + id * 730 + 90, code, "", "h2", listOf(Header("Content-Type", "application/json")), json(response), 90L + id * 31))
        }
        call(1, "GET", "https://api.example.com/v1/products?page=1", 200, null, """{"page":1,"items":[{"id":1,"name":"Lamp","price":39.5,"tags":["home","light"]},{"id":2,"name":"Chair","price":120,"stock":null}],"more":true}""")
        call(2, "POST", "https://api.example.com/v1/login", 401, json("""{"user":"ana"}"""), """{"error":"expired"}""")
        call(3, "POST", "https://api.example.com/graphql", 200, json("{}"), """{"data":{"cart":{"total":159.5}}}""", GraphQLInfo("Cart", GraphQLOperationType.QUERY, "query Cart(\$id: ID!) { cart(id: \$id) { total } }", """{"id":"7"}"""))
        call(4, "GET", "https://img.example.com/lamp.png", 304, null, "")
        say(InspectorEvent.HttpRequest("5", t + 4000, "GET", "https://down.example.com/health", emptyList(), null, null, ClientLibrary.KTOR))
        say(InspectorEvent.HttpFailure("5", t + 9000, "java.net.SocketTimeoutException: timeout", 5000))
        say(InspectorEvent.WsConnect("6", t + 5000, "wss://live.example.com/prices", emptyList(), ClientLibrary.OKHTTP))
        say(InspectorEvent.WsOpen("6", t + 5100, 101, emptyList()))
        say(InspectorEvent.WsFrame("6", t + 5200, Direction.SENT, FrameType.TEXT, json("""{"subscribe":"lamp"}""")))
        say(InspectorEvent.WsFrame("6", t + 5300, Direction.RECEIVED, FrameType.TEXT, json("""{"lamp":38.9}""")))
        thread(isDaemon = true) {
            socket.getInputStream().bufferedReader().forEachLine { line ->
                ThrottleCodec.decode(line)?.let { throttles += it }
                val (id, request) = DbCodec.decodeRequest(line) ?: return@forEachLine
                requests += request!!
                write(DbCodec.encodeResult(id, answer(request)))
            }
        }
    }

    private fun answer(request: DbRequest): DbResult = when (request) {
        DbRequest.ListDatabases -> DbResult.Databases(listOf(DbInfo("shop.db", "Room", size = 40_960)))
        is DbRequest.ListTables -> DbResult.Tables(
            listOf(DbTable("products", false, listOf(DbColumn("id", "INTEGER", primaryKey = 1), DbColumn("name", "TEXT"), DbColumn("details", "TEXT")), null)),
        )
        is DbRequest.Rows -> DbResult.Rows(
            (1L..30).map { DbRow(listOf(DbValue.Integer(it)), listOf(DbValue.Integer(it), DbValue.Text("Product $it"), if (it % 3 == 0L) DbValue.Null else DbValue.Text("""{"color":"green","size":$it}"""))) }, 230,
        )
        is DbRequest.Execute -> DbResult.Executed(listOf("n"), listOf(DbRow(emptyList(), listOf(DbValue.Integer(230)))), false, 1, 0, 3, false)
        else -> DbResult.Changed(1)
    }

    private fun window(dark: Boolean = false, test: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1280, 800) {
        state.start()
        setContent { PeepholeTheme(dark || state.theme == ThemeChoice.DARK) { MainWindow(state) } }
        appears("/prices")
        test()
    }

    private fun ComposeUiTest.appears(text: String) =
        waitUntil("\"$text\" appears", 10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.gone(text: String) =
        waitUntil("\"$text\" disappears", 10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }
    private fun ComposeUiTest.click(text: String) = onAllNodesWithText(text).onFirst().performClick()

    private fun ComposeUiTest.picture(name: String) {
        waitForIdle()
        val file = File("build/screenshots/$name.png").apply { parentFile.mkdirs() }
        ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", file)
    }

    @Test
    fun showsAndFiltersCalls() = window {
        click("/v1/products?page=1")
        appears("\"Lamp\"")
        picture("network")
        onNodeWithContentDescription("Find").performTextInput("chair")
        appears("1/1")
        click("Collapse")
        onNodeWithContentDescription("Filter by URL, operation, status or body").performTextInput("expired")
        gone("/prices")
        appears("/v1/login")
        onNodeWithContentDescription("Filter by URL, operation, status or body").performTextReplacement("nothing like this")
        appears("No calls match the filters")
    }

    @Test
    fun showsGraphQLAndWebSockets() = window(dark = true) {
        click("Cart  /graphql")
        click("Overview")
        appears("query Cart")
        picture("graphql-overview")
        click("/prices")
        click("Messages")
        appears("""{"subscribe":"lamp"}""")
        click("""{"lamp":38.9}""")
        appears("38.9")
        picture("websocket")
    }

    @Test
    fun dragsOverMessagesToCopyThem() = window {
        click("/prices")
        click("Messages")
        appears("""{"subscribe":"lamp"}""")
        val row = onNodeWithText("""{"subscribe":"lamp"}""")
        row.performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(0f, 10f))
            moveBy(Offset(0f, height.toFloat()))
            release()
        }
        appears("2 of 2 messages selected")
        picture("websocket-selection")
        if (!GraphicsEnvironment.isHeadless()) copiesTheSelection()
        row.performClick()
        gone("messages selected")
    }

    private fun ComposeUiTest.copiesTheSelection() {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        val before = runCatching { clipboard.getData(DataFlavor.stringFlavor) as String }.getOrNull()
        try {
            click("Copy selected")
            val copied = clipboard.getData(DataFlavor.stringFlavor) as String
            assertTrue("lamp\"}" in copied && "38.9" in copied, copied)
        } finally {
            before?.let { clipboard.setContents(StringSelection(it), null) }
        }
    }

    @Test
    fun changesTheNetworkSpeed() = window {
        click("No throttling")
        appears("400 kbps")
        picture("speeds")
        click("3G")
        waitUntil("the app is told", 5_000) { throttles.isNotEmpty() }
        assertEquals(NetworkSpeed.SLOW_3G.throttle, throttles.last())
        appears("3G")
        picture("speed")
    }

    @Test
    fun asksBeforeADeviceMayConnect() = window {
        onNodeWithText("Allow").performClick()
        gone("wants to send")
        assertEquals(listOf("pending:1"), approved.toList())
        click("Connect")
        appears("claude mcp add")
        picture("connect")
        click("Settings")
        appears("Keyboard shortcuts")
        click("Dark")
        assertEquals(ThemeChoice.DARK, state.theme)
        picture("settings")
        onNodeWithText("Open source licenses").performScrollTo().performClick()
        appears("Google Sans Flex")
        click("Google Sans Flex")
        appears("SIL OPEN FONT LICENSE")
        picture("licenses")
        onNodeWithContentDescription("Back to Settings (Esc)").performClick()
        appears("Keyboard shortcuts")
    }

    @Test
    fun everyProjectHasItsLicenseText() = runBlocking {
        val projects = loadProjects()
        assertTrue(projects.size > 20)
        projects.forEach { assertTrue(loadLicenseText(it).length > 500, it.name) }
    }

    @Test
    fun keepsTheSelectionAndFilterAcrossScreens() = window(dark = true) {
        picture("calls")
        click("/v1/login")
        appears("https://api.example.com/v1/login")
        click("Database")
        gone("/v1/login")
        click("Network")
        appears("https://api.example.com/v1/login")
        onNodeWithContentDescription("Close details (Esc)").performClick()
        gone("https://api.example.com/v1/login")
        click("GraphQL")
        gone("/v1/login")
        appears("1 of 6 calls")
        onNodeWithContentDescription("Filter by URL, operation, status or body").performTextInput("nothing")
        appears("Clear filters")
        picture("no-matches")
        click("Clear filters")
        appears("/v1/login")
    }

    @Test
    fun browsesAndEditsDatabases() = window {
        click("Database")
        appears("products")
        click("products")
        appears("Product 1")
        appears("1–30 of 230")
        picture("database")
        onNodeWithText("Product 2").performMouseInput { doubleClick() }
        appears("Delete row")
        onNodeWithContentDescription("Empty").performTextReplacement("Stool")
        onNodeWithText("Save").performClick()
        gone("Delete row")
        waitUntil("saved", 5_000) { requests.any { it is DbRequest.Update } }
        assertEquals(DbRequest.Update("shop.db", "products", listOf(DbValue.Integer(2)), "name", DbValue.Text("Stool")), requests.first { it is DbRequest.Update })

        click("SQL")
        onNodeWithContentDescription("SELECT * FROM …").performTextInput("SELECT count(*) AS n FROM products")
        onNodeWithText("Run").performClick()
        appears("1 row ·")
        assertIs<DbRequest.Execute>(requests.last { it is DbRequest.Execute })
        picture("sql")
    }
}
