package np.com.manjultamrakar.peephole.engine.connection

import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkSpeed
import np.com.manjultamrakar.peephole.engine.model.SessionKey
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import np.com.manjultamrakar.peephole.protocol.DbCodec
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.EventCodec
import np.com.manjultamrakar.peephole.protocol.FEATURE_DATABASE
import np.com.manjultamrakar.peephole.protocol.FEATURE_THROTTLING
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.PROTOCOL_VERSION
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import org.junit.After
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class InspectorClientTest {
    private val tasks = LinkedBlockingQueue<Runnable>()
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val key = SessionKey("phone", "com.example")

    @Volatile
    private var reachable = true

    private val transport = object : Transport {
        override fun poll() =
            if (reachable) DeviceSnapshot(listOf(DeviceState("phone", "Phone", true, listOf("com.example"))))
            else DeviceSnapshot(emptyList(), "no adb", available = false)

        override fun open(serial: String, processName: String): AppLink {
            if (serial != "phone") throw IOException("unknown device")
            val socket = Socket(server.inetAddress, server.localPort)
            return object : AppLink {
                override val input = socket.getInputStream()
                override val output = socket.getOutputStream()
                override fun close() = socket.close()
            }
        }
    }
    private val client = InspectorClient(listOf(transport), tasks::add)

    @After
    fun close() {
        client.close()
        server.close()
    }

    private fun runUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue(System.nanoTime() < deadline, "timed out; status ${client.status}")
            tasks.poll(50, TimeUnit.MILLISECONDS)?.run()
            client.drain()
        }
    }

    private fun Socket.say(line: String) = getOutputStream().run {
        write((line + "\n").toByteArray())
        flush()
    }

    private fun hello(version: Int = PROTOCOL_VERSION, features: List<String> = listOf(FEATURE_DATABASE)) =
        EventCodec.encode(Envelope(0, InspectorEvent.Hello(1, version, "com.example", "com.example", "Example", 7, "0.2.0", features)))

    private fun connect(): Socket {
        client.start()
        runUntil { client.snapshot.available }
        client.select(key)
        return server.accept()
    }

    @Test
    fun streamsEventsAndAnswersRequests() {
        val app = connect()
        app.say(hello())
        app.say(EventCodec.encode(Envelope(1, InspectorEvent.HttpRequest("a", 1, "GET", "https://x.dev/1", emptyList(), null, null, ClientLibrary.OKHTTP))))
        app.say(EventCodec.encode(Envelope(2, InspectorEvent.HttpResponse("a", 2, 200, "OK", null, emptyList(), null, 5))))
        runUntil { client.store.session(key).entries.any { (it as HttpEntry).response != null } }
        runUntil { client.status.state == ConnectionState.CONNECTED }
        assertTrue(client.supportsDatabase)

        var result: DbResult? = null
        client.request(DbRequest.ListDatabases) { result = it }
        val (id, request) = assertNotNull(DbCodec.decodeRequest(app.getInputStream().bufferedReader().readLine()))
        assertEquals(DbRequest.ListDatabases, request)
        app.say(DbCodec.encodeResult(id, DbResult.Databases(emptyList())))
        runUntil { result != null }
        assertIs<DbResult.Databases>(result)
    }

    @Test
    fun reconnectsAfterTheAppRestarts() {
        connect().run {
            say(hello())
            runUntil { client.status.state == ConnectionState.CONNECTED }
            close()
        }
        runUntil { client.status.state == ConnectionState.WAITING }
        server.accept().say(hello())
        runUntil { client.status.state == ConnectionState.CONNECTED }
    }

    private fun Socket.nextThrottle() = ThrottleCodec.decode(getInputStream().bufferedReader().readLine())

    @Test
    fun keepsTheSpeedWhenTheAppRestarts() {
        connect().run {
            say(hello(features = listOf(FEATURE_THROTTLING)))
            runUntil { client.status.state == ConnectionState.CONNECTED }
            assertTrue(client.supportsThrottling)
            client.speed = NetworkSpeed.SLOW_3G
            assertEquals(NetworkSpeed.SLOW_3G.throttle, nextThrottle())
            close()
        }
        runUntil { client.status.state == ConnectionState.WAITING }
        server.accept().run {
            say(hello(features = listOf(FEATURE_THROTTLING)))
            runUntil { client.status.state == ConnectionState.CONNECTED }
            assertEquals(NetworkSpeed.SLOW_3G.throttle, nextThrottle())
        }
        client.reconnect()
        assertEquals(NetworkSpeed.SLOW_3G, client.speed)
        client.select(SessionKey("phone", "com.other"))
        assertEquals(NetworkSpeed.FULL, client.speed)
    }

    @Test
    fun olderLibrariesDoNotSupportThrottling() {
        connect().say(hello())
        runUntil { client.status.state == ConnectionState.CONNECTED }
        assertTrue(!client.supportsThrottling)
    }

    @Test
    fun refusesAnotherProtocolVersion() {
        connect().say(hello(version = 99))
        runUntil { client.status.state == ConnectionState.INCOMPATIBLE }
        var result: DbResult? = null
        client.request(DbRequest.ListDatabases) { result = it }
        runUntil { result != null }
        assertIs<DbResult.Error>(result)
    }

    @Test
    fun connectsOnceTheTransportBecomesAvailable() {
        reachable = false
        client.start()
        runUntil { client.snapshot.error == "no adb" }
        client.select(key)
        reachable = true
        client.refreshDevices()
        runUntil { client.snapshot.available }
        server.accept().say(hello())
        runUntil { client.status.state == ConnectionState.CONNECTED }
    }
}
