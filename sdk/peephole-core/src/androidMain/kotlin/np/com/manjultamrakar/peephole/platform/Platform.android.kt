package np.com.manjultamrakar.peephole.platform

import android.util.Log
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream

internal actual class Lock {
    actual fun <T> withLock(block: () -> T): T = synchronized(this) { block() }
}

internal actual fun currentTimeMillis(): Long = System.currentTimeMillis()

internal actual fun logLine(tag: String, line: String) {
    try {
        Log.d(tag, line)
    } catch (_: Throwable) {
    }
}

internal actual fun gunzip(bytes: ByteArray, maxBytes: Long): Pair<ByteArray, Boolean>? {
    if (bytes.size < 2 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) return null
    val out = ByteArrayOutputStream()
    var complete = false
    try {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buf = ByteArray(8192)
            while (out.size() < maxBytes) {
                val n = input.read(buf)
                if (n < 0) {
                    complete = true
                    break
                }
                out.write(buf, 0, n)
            }
        }
    } catch (_: Exception) {
    }
    return out.toByteArray() to complete
}

internal actual fun decodeText(bytes: ByteArray, charset: String?, strict: Boolean): String? {
    val cs = try {
        charset?.let { Charset.forName(it) }
    } catch (_: Exception) {
        null
    } ?: Charsets.UTF_8
    if (!strict) return String(bytes, cs)
    return try {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}

internal actual fun canonicalPath(path: String): String = File(path).canonicalPath

internal actual fun fileSize(path: String): Long = File(path).let { if (it.isFile) it.length() else -1 }

internal actual fun isOutOfMemory(e: Throwable): Boolean = e is OutOfMemoryError
