package np.com.manjultamrakar.peephole.protocol

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SamplesTest {
    @Test
    fun understandsEveryFieldOfTheReactNativeLibrary() {
        val lines = File("samples/react-native.ndjson").readLines()
        assertTrue(lines.size > 10)
        for (line in lines) {
            val envelope = assertNotNull(EventCodec.decode(line), line)
            assertEquals(Json.parse(line), Json.parse(EventCodec.encode(envelope)))
        }
    }
}
