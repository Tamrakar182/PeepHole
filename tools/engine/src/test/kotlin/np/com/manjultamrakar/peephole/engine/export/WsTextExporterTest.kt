package np.com.manjultamrakar.peephole.engine.export

import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.FrameType
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import kotlin.test.Test
import kotlin.test.assertEquals

class WsTextExporterTest {
    private val sent = InspectorEvent.WsFrame("w", 1_000, Direction.SENT, FrameType.TEXT, Body(text = "{\"a\":1}\n", size = 8))
    private val received = InspectorEvent.WsFrame("w", 2_000, Direction.RECEIVED, FrameType.BINARY, Body(base64 = "AQI=", size = 2))
    private val closed = InspectorEvent.WsClosed("w", 3_000, 1000, "bye")

    @Test
    fun aSingleMessageIsCopiedAsItIs() = assertEquals("{\"a\":1}\n", WsTextExporter.messages(listOf(sent)))

    @Test
    fun severalMessagesHaveTimesAndDirections() = assertEquals(
        """
        ↑ ${EntryText.time(1_000)}
        {"a":1}


        ↓ ${EntryText.time(2_000)}
        <binary message, 2 bytes>

        • ${EntryText.time(3_000)}
        Closed 1000 bye
        """.trimIndent(),
        WsTextExporter.messages(listOf(sent, received, closed)),
    )
}
