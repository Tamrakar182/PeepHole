package np.com.manjultamrakar.peephole.okhttp

import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.capture.Throttling
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import np.com.manjultamrakar.peephole.protocol.Throttle
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

class SlowNetworkTest {
    private val server = MockWebServer()
    private val events = CopyOnWriteArrayList<InspectorEvent>()
    private val listener: (InspectorEvent) -> Unit = { events.add(it) }
    private val client = OkHttpClient.Builder().addInterceptor(PeepholeInterceptor()).build()

    @Before
    fun setUp() {
        Peephole.addEventListener(listener)
        server.start()
    }

    @After
    fun tearDown() {
        Throttling.apply(Throttle.NONE)
        Peephole.removeEventListener(listener)
        server.shutdown()
    }

    private fun call(upload: Int = 0) =
        client.newCall(Request.Builder().url(server.url("/a")).apply { if (upload > 0) post(ByteArray(upload).toRequestBody()) }.build())

    @Test
    fun delaysTheRequestAndSpreadsTheResponse() {
        server.enqueue(MockResponse().setBody("x".repeat(10_000)))
        Throttling.apply(Throttle(latencyMs = 200, downloadKbps = 160, uploadKbps = 80))
        val (response, toHeaders) = measureTimedValue { call(upload = 1_000).execute() }
        assertTrue(toHeaders.inWholeMilliseconds in 290..900, "$toHeaders")
        val (text, toEnd) = measureTimedValue { response.body!!.string() }
        assertEquals("x".repeat(10_000), text)
        assertTrue(toEnd.inWholeMilliseconds in 450..1_200, "$toEnd")
        assertTrue(events.filterIsInstance<InspectorEvent.HttpResponse>().single().durationMs >= 290)
    }

    @Test
    fun offlineCallsFailAndAreRecorded() {
        Throttling.apply(Throttle(offline = true))
        assertFailsWith<UnknownHostException> { call().execute() }
        assertEquals(0, server.requestCount)
        assertTrue("offline" in events.filterIsInstance<InspectorEvent.HttpFailure>().single().error)
    }

    @Test
    fun cancellingEndsTheWait() {
        Throttling.apply(Throttle(latencyMs = 10_000))
        val call = call()
        thread {
            TimeUnit.MILLISECONDS.sleep(100)
            call.cancel()
        }
        val took = measureTime { assertFailsWith<IOException> { call.execute() } }
        assertTrue(took.inWholeMilliseconds < 2_000, "$took")
    }
}
