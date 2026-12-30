package np.com.manjultamrakar.peephole.transport.hub

import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DeviceInfo
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import org.junit.After
import java.io.BufferedReader
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.file.Files
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HubTest {
    private val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
    private val settings = HubSettings(Files.createTempDirectory("peephole").toFile())
    private val transports = ArrayList<HubTransport>()

    private fun tool() = HubTransport(settings, port).also { transports += it }

    private val http = HttpClient.newHttpClient()

    @After
    fun close() = transports.forEach { it.close() }

    private inner class App(host: String = "127.0.0.1", key: String? = null, origin: String? = null) : WebSocket.Listener {
        val received = LinkedBlockingQueue<String>()
        val closed = java.util.concurrent.CountDownLatch(1)
        private val text = StringBuilder()
        val socket: WebSocket = http.newWebSocketBuilder()
            .apply { origin?.let { header("Origin", it) } }
            .buildAsync(URI("ws://$host:$port/app"), this).get(5, TimeUnit.SECONDS)

        init {
            say(InspectorEvent.Hello(1, PROTOCOL_VERSION, "dev.app", "dev.app", "App", 1, "0.3.0", device = DeviceInfo("phone", "iPhone", key)), 0)
        }

        fun say(event: InspectorEvent, seq: Long) = say(EventCodec.encode(Envelope(seq, event)))

        fun say(line: String) {
            socket.sendText(line, true).get(5, TimeUnit.SECONDS)
        }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            text.append(data)
            if (last) {
                received += text.toString()
                text.clear()
            }
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? = null.also { closed.countDown() }
        override fun onError(webSocket: WebSocket, error: Throwable) = closed.countDown()
    }

    private fun failure(id: String) = InspectorEvent.HttpFailure(id, 1, "x".repeat(70_000), 1)

    private fun BufferedReader.event() = generateSequence { readLine() }.first { it.isNotEmpty() }.let { assertNotNull(EventCodec.decode(it)) }

    private fun eventually(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "timed out")
            Thread.sleep(20)
        }
    }

    @Test
    fun replaysAndStreamsToSeveralTools() {
        val first = tool()
        assertNull(first.poll().error)
        val app = App(key = "secret")
        app.say(failure("a"), 1)
        eventually { first.poll().devices.singleOrNull()?.apps == listOf("dev.app") }
        val second = tool()
        assertEquals("iPhone", second.poll().devices.single().displayName)
        for (t in listOf(first, second)) t.open("phone", "dev.app").use { link ->
            val reader = link.input.bufferedReader()
            val hello = reader.event().event as InspectorEvent.Hello
            assertNull(hello.device?.key, "the key must not reach tools")
            assertEquals(1, reader.event().seq)
        }
    }

    @Test
    fun routesRequestsOfSeveralToolsWithTheSameIds() {
        val tool = tool()
        tool.poll()
        val app = App()
        eventually { tool.poll().devices.isNotEmpty() }
        val links = List(2) { tool.open("phone", "dev.app") }
        val readers = links.map { it.input.bufferedReader().also { r -> r.event() } }
        listOf("one", "two").forEachIndexed { i, db ->
            links[i].output.write((DbCodec.encodeRequest(7, DbRequest.ListTables(db)) + "\n").toByteArray())
        }
        repeat(2) {
            val (id, request) = assertNotNull(DbCodec.decodeRequest(assertNotNull(app.received.poll(5, TimeUnit.SECONDS))))
            app.say(DbCodec.encodeResult(id, DbResult.Error((request as DbRequest.ListTables).database)))
        }
        val answers = readers.map { r ->
            val line = generateSequence { r.readLine() }.first { it.isNotEmpty() }
            DbCodec.decodeResult(np.com.manjultamrakar.peephole.protocol.Json.parseOrNull(line) as Map<*, *>)
        }
        assertEquals(listOf(7L to DbResult.Error("one"), 7L to DbResult.Error("two")), answers.toList())
        links.forEach { it.close() }
    }

    @Test
    fun throttlingEndsWithTheToolThatAskedForIt() {
        val tool = tool()
        tool.poll()
        val app = App()
        eventually { tool.poll().devices.isNotEmpty() }
        val links = List(2) { tool.open("phone", "dev.app").also { it.input.bufferedReader().event() } }
        val slow = Throttle(latencyMs = 300)
        links[0].output.write((ThrottleCodec.encode(slow) + "\n").toByteArray())
        assertEquals(slow, ThrottleCodec.decode(assertNotNull(app.received.poll(5, TimeUnit.SECONDS))))
        links[1].close()
        assertNull(app.received.poll(300, TimeUnit.MILLISECONDS))
        links[0].close()
        assertEquals(Throttle.NONE, ThrottleCodec.decode(assertNotNull(app.received.poll(5, TimeUnit.SECONDS))))
    }

    @Test
    fun anotherToolTakesOver() {
        val first = tool()
        val second = tool()
        first.poll()
        second.poll()
        val app = App()
        first.close()
        assertTrue(app.closed.await(5, TimeUnit.SECONDS))
        assertNull(second.poll().error)
        App()
        eventually { second.poll().devices.size == 1 }
    }

    @Test
    fun refusesWebPages() {
        tool().poll()
        assertFailsWith<ExecutionException> { App(origin = "https://evil.example") }
        App(origin = "http://127.0.0.1:$port")
        Socket("127.0.0.1", port).use {
            it.getOutputStream().write("GET /app HTTP/1.1\r\nHost: evil.example:$port\r\nOrigin: http://evil.example:$port\r\nSec-WebSocket-Key: a\r\n\r\n".toByteArray())
            assertTrue(it.getInputStream().bufferedReader().readLine().contains("403"))
        }
    }

    @Test
    fun reportsAPortTakenByAnotherProgram() {
        ServerSocket(port, 5, InetAddress.getByName("127.0.0.1")).use { other ->
            Thread { val _ = runCatching { while (true) other.accept().close() } }.apply { isDaemon = true }.start()
            assertFalse(tool().poll().available)
        }
    }

    @Test
    fun devicesOnTheNetworkNeedWifiAndApproval() {
        val lan = NetworkInterface.networkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses().toList() }.firstOrNull { it is java.net.Inet4Address }?.hostAddress
        org.junit.Assume.assumeNotNull(lan)
        val tool = tool()
        tool.poll()
        assertFailsWith<ExecutionException> { App(lan!!) }

        settings.wifiEnabled = true
        tool.poll()
        val app = App(lan!!, key = "secret")
        app.say(failure("a"), 1)
        eventually { tool.poll().devices.isNotEmpty() }
        val waiting = tool.poll().devices.single()
        assertTrue(waiting.needsApproval)
        assertEquals(emptyList(), waiting.apps)
        Socket(lan, port).use {
            it.getOutputStream().write("PEEPHOLE devices\n".toByteArray())
            assertTrue(it.getInputStream().bufferedReader().readLine().contains("404"))
        }

        tool.approve(waiting.serial)
        eventually { tool.poll().devices.singleOrNull()?.serial == "phone" }
        app.socket.abort()
        eventually { tool.poll().devices.isEmpty() }
        App(lan, key = "secret")
        eventually { tool.poll().devices.singleOrNull()?.serial == "phone" }
        App(lan, key = "a stranger that knows the id")
        eventually { tool.poll().devices.count { it.needsApproval } == 1 }
    }

    @Test
    fun remembersDevicesWithoutAKeyWhileItRuns() {
        val lan = NetworkInterface.networkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses().toList() }.firstOrNull { it is java.net.Inet4Address }?.hostAddress
        org.junit.Assume.assumeNotNull(lan)
        settings.wifiEnabled = true
        val tool = tool()
        tool.poll()
        val app = App(lan!!)
        eventually { tool.poll().devices.isNotEmpty() }
        tool.approve(tool.poll().devices.single().serial)
        eventually { tool.poll().devices.singleOrNull()?.serial == "phone" }
        app.socket.abort()
        eventually { tool.poll().devices.isEmpty() }
        App(lan)
        eventually { tool.poll().devices.singleOrNull()?.serial == "phone" }
    }
}
