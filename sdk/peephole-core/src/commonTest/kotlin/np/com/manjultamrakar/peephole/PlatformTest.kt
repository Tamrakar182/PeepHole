package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.capture.BodyCapture
import np.com.manjultamrakar.peephole.core.EventHub
import np.com.manjultamrakar.peephole.platform.codePointLength
import np.com.manjultamrakar.peephole.platform.takeCodePoints
import np.com.manjultamrakar.peephole.platform.urlDecode
import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.Envelope
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlatformTest {
    private val gzip = Base64Codec.decode("H4sIAAAAAAAA/8tIzcnJV0ivyiwAABlq0t8KAAAA")

    @Test
    fun gunzips() {
        val body = BodyCapture.fromBytes(gzip, "text/plain", gzip.size.toLong(), 1000, "gzip")
        assertEquals("hello gzip", body.text)
        assertEquals(false, body.truncated)
        assertEquals(10, body.size)
    }

    @Test
    fun cutGzipIsMarkedTruncated() {
        val body = BodyCapture.fromBytes(gzip.copyOf(gzip.size - 9), "text/plain", gzip.size - 9L, 1000, "gzip")
        assertTrue(body.truncated)
    }

    @Test
    fun decodesCharsets() {
        val latin = byteArrayOf('c'.code.toByte(), 'a'.code.toByte(), 'f'.code.toByte(), 0xe9.toByte())
        assertEquals("café", BodyCapture.fromBytes(latin, "text/plain; charset=ISO-8859-1", 4, 100).text)
        assertEquals("café", BodyCapture.fromBytes("café".encodeToByteArray(), "text/plain; charset=nonsense", 5, 100).text)
        assertEquals("caf\uFFFD", BodyCapture.fromBytes(latin, "text/plain", 4, 100).text)
        assertNull(BodyCapture.fromBytes(latin, null, 4, 100).text)
    }

    @Test
    fun countsCodePoints() {
        assertEquals(3, "a😀b".codePointLength())
        assertEquals("a😀", "a😀b".takeCodePoints(2))
        assertEquals("a", "a".takeCodePoints(5))
    }

    @Test
    fun decodesUrls() {
        assertEquals("a b é&", urlDecode("a+b%20%C3%A9%26"))
        assertFailsWith<IllegalArgumentException> { urlDecode("%4") }
        assertFailsWith<IllegalArgumentException> { urlDecode("%zz") }
    }

    @Test
    fun hubReplaysThenStreams() {
        val hub = EventHub { emptyList() }
        hub.config = PeepholeConfig(bufferSize = 2)
        fun event(id: String) = InspectorEvent.HttpFailure(id, 1, "x", 1)
        listOf("a", "b", "c").forEach { hub.emit(event(it)) }
        val live = ArrayList<Envelope>()
        val sink = np.com.manjultamrakar.peephole.core.EventSink { live += it }
        assertEquals(listOf(2L, 3L), hub.attach(sink).map { it.seq })
        hub.emit(event("d"))
        hub.detach(sink)
        hub.emit(event("e"))
        assertEquals(listOf(4L), live.map { it.seq })
    }
}
