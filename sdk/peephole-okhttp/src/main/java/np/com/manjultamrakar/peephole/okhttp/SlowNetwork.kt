package np.com.manjultamrakar.peephole.okhttp

import np.com.manjultamrakar.peephole.capture.Throttling
import okhttp3.Call
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException

private const val CANCEL_CHECK_MS = 50L

internal fun waitToSend(call: Call, bodyBytes: Long) {
    if (!Throttling.isActive) return
    pause(call, Throttling.requestDelay(bodyBytes))
    if (Throttling.isOffline) throw UnknownHostException("Unable to resolve host \"${call.request().url.host}\": Peephole simulates being offline")
}

internal fun slowedDown(response: Response, call: Call): Response {
    val body = response.body ?: return response
    if (!Throttling.isActive || response.code == 101) return response
    val source = object : ForwardingSource(body.source()) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            val count = super.read(sink, minOf(byteCount, Throttling.chunkBytes.toLong()))
            if (count > 0) pause(call, Throttling.downloadDelay(count))
            return count
        }
    }
    return response.newBuilder().body(source.buffer().asResponseBody(body.contentType(), body.contentLength())).build()
}

private fun pause(call: Call, ms: Long) {
    val end = System.nanoTime() + ms * 1_000_000
    while (true) {
        val left = (end - System.nanoTime()) / 1_000_000
        if (left <= 0) return
        if (call.isCanceled()) throw IOException("Canceled")
        try {
            Thread.sleep(minOf(left, CANCEL_CHECK_MS))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("interrupted")
        }
    }
}
