package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.capture.BodyCapture
import np.com.manjultamrakar.peephole.capture.BridgeCapture
import np.com.manjultamrakar.peephole.protocol.ClientLibrary
import np.com.manjultamrakar.peephole.protocol.GraphQLOperationType
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BridgeCaptureTest {
    @Test
    fun completesWhatFlutterReports() {
        val events = mutableListOf<InspectorEvent>()
        val listener: (InspectorEvent) -> Unit = { events += it }
        val lines = File("../../protocol/samples/flutter.ndjson").readLines()
        Peephole.addEventListener(listener)
        try {
            lines.forEach(BridgeCapture::emit)
            BridgeCapture.emit("garbage")
        } finally {
            Peephole.removeEventListener(listener)
        }
        assertEquals(lines.size, events.size)

        val request = events.filterIsInstance<InspectorEvent.HttpRequest>().first()
        assertEquals(ClientLibrary.DART, request.client)
        assertEquals("Me", request.graphql?.operationName)
        assertTrue(assertNotNull(request.body?.text).contains("query Me"))
        assertEquals(BodyCapture.REDACTED, request.headers.single { it.name == "authorization" }.value)

        val responses = events.filterIsInstance<InspectorEvent.HttpResponse>()
        assertEquals("""{"a":"é"}""", responses.first().body?.text)
        assertNotNull(responses.firstNotNullOfOrNull { it.body?.base64 }, "binary bodies stay binary")
        assertNotNull(events.filterIsInstance<InspectorEvent.HttpFailure>().singleOrNull())

        val frames = events.filterIsInstance<InspectorEvent.WsFrame>()
        assertEquals("subscribe · OnMsg #1", frames.first().label)
        assertEquals(GraphQLOperationType.SUBSCRIPTION, frames.first().graphql?.operationType)
        assertNull(frames.last().payload.text)
        assertEquals(1000, events.filterIsInstance<InspectorEvent.WsClosed>().single().code)
    }

    @Test
    fun appliesOnlyTheGivenOptions() {
        val config = BridgeCapture.config("""{"maxBodyBytes":5,"redactHeaders":["X-Key"]}""")
        assertEquals(5, config.maxBodyBytes)
        assertEquals(setOf("X-Key"), config.redactHeaders)
        assertEquals(PeepholeConfig(), BridgeCapture.config("{}"))
    }
}
