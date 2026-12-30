package np.com.manjultamrakar.peephole.ktor

import io.ktor.client.call.replaceResponse
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import kotlinx.coroutines.delay
import kotlinx.io.IOException
import np.com.manjultamrakar.peephole.capture.Throttling

internal suspend fun waitToSend(bodyBytes: Long) {
    if (!Throttling.isActive) return
    delay(Throttling.requestDelay(bodyBytes))
    if (Throttling.isOffline) throw IOException("Peephole simulates being offline")
}

internal suspend fun slowedDown(response: HttpResponse): HttpResponse {
    val source = response.bodyAsChannel()
    val slow = response.writer(autoFlush = true) {
        val buffer = ByteArray(Throttling.chunkBytes)
        while (true) {
            val count = source.readAvailable(buffer)
            if (count < 0) break
            delay(Throttling.downloadDelay(count.toLong()))
            channel.writeFully(buffer, 0, count)
        }
        source.closedCause?.let { throw it }
    }.channel
    return response.call.replaceResponse { slow }.response
}
