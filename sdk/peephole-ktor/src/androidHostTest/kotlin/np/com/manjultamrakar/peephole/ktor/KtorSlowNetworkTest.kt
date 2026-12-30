package np.com.manjultamrakar.peephole.ktor

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.capture.Throttling
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Throttle
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

class KtorSlowNetworkTest {
    private val server = MockWebServer()
    private val events = CopyOnWriteArrayList<InspectorEvent>()
    private val listener: (InspectorEvent) -> Unit = { events.add(it) }
    private val client = HttpClient(OkHttp) { install(PeepholePlugin) }
    private val text = "x".repeat(10_000)

    @Before
    fun setUp() {
        Peephole.addEventListener(listener)
        server.start()
    }

    @After
    fun tearDown() {
        Throttling.apply(Throttle.NONE)
        Peephole.removeEventListener(listener)
        client.close()
        server.shutdown()
    }

    @Test
    fun delaysTheRequestAndTheResponse() = runBlocking {
        server.enqueue(MockResponse().setBody(text))
        Throttling.apply(Throttle(latencyMs = 200, downloadKbps = 160, uploadKbps = 80))
        val (body, took) = measureTimedValue { client.post(server.url("/a").toString()) { setBody("y".repeat(1_000)) }.bodyAsText() }
        assertEquals(text, body)
        assertTrue(took.inWholeMilliseconds in 750..2_500, "$took")
        repeat(100) { if (events.none { it is InspectorEvent.HttpResponse }) delay(20) }
        assertEquals(text, events.filterIsInstance<InspectorEvent.HttpResponse>().single().body?.text)
    }

    @Test
    fun streamsArriveInPieces() = runBlocking {
        server.enqueue(MockResponse().setBody(text))
        Throttling.apply(Throttle(downloadKbps = 160))
        client.prepareGet(server.url("/a").toString()).execute { response ->
            val channel = response.bodyAsChannel()
            val first = measureTime { channel.readAvailable(ByteArray(100)) }
            assertTrue(first.inWholeMilliseconds < 400, "$first")
        }
    }

    @Test
    fun offlineCallsFailAndAreRecorded() = runBlocking {
        Throttling.apply(Throttle(offline = true))
        assertFailsWith<IOException> { client.get(server.url("/a").toString()) }
        assertEquals(0, server.requestCount)
        assertTrue("offline" in events.filterIsInstance<InspectorEvent.HttpFailure>().single().error)
    }
}
