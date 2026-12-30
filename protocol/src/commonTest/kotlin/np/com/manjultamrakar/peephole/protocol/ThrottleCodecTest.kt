package np.com.manjultamrakar.peephole.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ThrottleCodecTest {
    @Test
    fun keepsEveryValue() {
        for (throttle in listOf(Throttle.NONE, Throttle(560, 1440, 675), Throttle(offline = true))) {
            assertEquals(throttle, ThrottleCodec.decode(ThrottleCodec.encode(throttle)))
        }
        assertFalse(Throttle.NONE.isActive)
    }

    @Test
    fun ignoresOtherMessages() {
        assertNull(ThrottleCodec.decode(DbCodec.encodeRequest(1, DbRequest.ListDatabases)))
        assertNull(ThrottleCodec.decode("nonsense"))
        assertNull(DbCodec.decodeRequest(ThrottleCodec.encode(Throttle.NONE)))
    }

    @Test
    fun negativeValuesMeanNoLimit() {
        assertEquals(Throttle.NONE, ThrottleCodec.decode("""{"t":"throttle","latencyMs":-1,"downloadKbps":-5}"""))
    }
}
