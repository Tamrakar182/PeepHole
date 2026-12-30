package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.capture.Lane
import np.com.manjultamrakar.peephole.capture.Throttling
import np.com.manjultamrakar.peephole.core.EventHub
import np.com.manjultamrakar.peephole.core.EventSink
import np.com.manjultamrakar.peephole.protocol.Throttle
import np.com.manjultamrakar.peephole.protocol.ThrottleCodec
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThrottlingTest {
    private val slow = Throttle(latencyMs = 300, downloadKbps = 80, uploadKbps = 8)

    @AfterTest
    fun reset() {
        Throttling.observe(null)
        Throttling.apply(Throttle.NONE)
    }

    @Test
    fun callsShareTheBandwidth() {
        var now = 0L
        val lane = Lane(80) { now }
        assertEquals(1000, lane.reserve(10_000))
        assertEquals(1500, lane.reserve(5_000))
        now = 10_000_000
        assertEquals(100, lane.reserve(1_000))
        assertEquals(1000, lane.chunkBytes)
        assertEquals(0, Lane(0) { now }.reserve(1_000_000))
    }

    @Test
    fun smallPiecesAddUp() {
        val lane = Lane(8_000) { 0 }
        repeat(9_999) { lane.reserve(1) }
        assertEquals(10, lane.reserve(1))
    }

    @Test
    fun endsWhenTheToolThatAskedForItLeaves() {
        val hub = EventHub { emptyList() }
        val first = EventSink {}
        val second = EventSink {}
        assertTrue(hub.throttle(first, ThrottleCodec.encode(slow)))
        assertFalse(hub.throttle(first, "{}"))
        assertTrue(Throttling.requestDelay(100) in 390..400)
        hub.detach(second)
        assertTrue(Throttling.isActive)
        hub.detach(first)
        assertFalse(Throttling.isActive)
        assertEquals(0, Throttling.requestDelay(100))
    }

    @Test
    fun reportsChanges() {
        val seen = ArrayList<Throttle?>()
        Throttling.observe { seen += ThrottleCodec.decode(it) }
        Throttling.apply(slow)
        Throttling.apply(slow)
        Throttling.apply(Throttle.NONE)
        assertEquals(listOf<Throttle?>(Throttle.NONE, slow, Throttle.NONE), seen)
    }
}
