package np.com.manjultamrakar.peephole.ktor

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KtorOnIosTest {
    private val events = ArrayList<InspectorEvent>()
    private val listener: (InspectorEvent) -> Unit = { events += it }
    private val client = HttpClient(MockEngine { respond("{\"ok\":true}", HttpStatusCode.OK, headersOf("Content-Type", "application/json")) }) {
        install(PeepholePlugin)
    }

    @AfterTest
    fun tearDown() {
        Peephole.removeEventListener(listener)
        Peephole.shutdown()
    }

    @Test
    fun capturesOnlyOnceStarted() = runBlocking {
        Peephole.addEventListener(listener)
        client.get("https://api.test/before").bodyAsText()
        assertTrue(events.isEmpty())

        Peephole.start(port = 1)
        assertEquals("{\"ok\":true}", client.get("https://api.test/after").bodyAsText())
        repeat(100) { if (events.size < 2) delay(20) }
        assertEquals("https://api.test/after", (events[0] as InspectorEvent.HttpRequest).url)
        assertEquals("{\"ok\":true}", (events[1] as InspectorEvent.HttpResponse).body?.text)
    }
}
