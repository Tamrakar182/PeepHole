@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package np.com.manjultamrakar.peephole.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.stringByResolvingSymlinksInPath
import platform.Foundation.timeIntervalSince1970
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.ZLIB_VERSION
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

internal actual class Lock {
    private val lock = NSRecursiveLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

internal actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

internal actual fun logLine(tag: String, line: String) = println("$tag: $line")

internal actual fun gunzip(bytes: ByteArray, maxBytes: Long): Pair<ByteArray, Boolean>? {
    if (bytes.size < 2 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) return null
    val chunks = ArrayList<ByteArray>()
    var total = 0L
    var complete = false
    memScoped {
        val stream = alloc<z_stream>()
        if (inflateInit2_(stream.ptr, 15 + 16, ZLIB_VERSION, sizeOf<z_stream>().convert()) != Z_OK) return null
        try {
            val buffer = ByteArray(8192)
            bytes.usePinned { input ->
                buffer.usePinned { output ->
                    stream.next_in = input.addressOf(0).reinterpret<UByteVar>()
                    stream.avail_in = bytes.size.convert()
                    while (total < maxBytes) {
                        stream.next_out = output.addressOf(0).reinterpret<UByteVar>()
                        stream.avail_out = buffer.size.convert()
                        val status = inflate(stream.ptr, Z_NO_FLUSH)
                        val n = buffer.size - stream.avail_out.toInt()
                        if (n > 0) chunks += buffer.copyOf(n)
                        total += n
                        if (status == Z_STREAM_END) complete = true
                        if (status != Z_OK || (n == 0 && stream.avail_in.toInt() == 0)) break
                    }
                }
            }
        } finally {
            inflateEnd(stream.ptr)
        }
    }
    val out = ByteArray(total.toInt())
    var offset = 0
    for (c in chunks) {
        c.copyInto(out, offset)
        offset += c.size
    }
    return out to complete
}

internal actual fun decodeText(bytes: ByteArray, charset: String?, strict: Boolean): String? {
    val encoding = charset?.let(::encodingOf)
    if (encoding == null || encoding == UTF8) {
        if (!strict) return bytes.decodeToString()
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }
    }
    if (bytes.isEmpty()) return ""
    val text = NSString.create(data = bytes.toNSData(), encoding = encoding)?.toString()
    return text ?: if (strict) null else bytes.decodeToString()
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

private const val UTF8: ULong = 4u

private fun encodingOf(name: String): ULong? {
    @Suppress("UNCHECKED_CAST")
    val cfName = CFBridgingRetain(name) as CFStringRef? ?: return null
    val encoding = CFStringConvertIANACharSetNameToEncoding(cfName)
    CFRelease(cfName)
    return if (encoding == kCFStringEncodingInvalidId) null else CFStringConvertEncodingToNSStringEncoding(encoding)
}

@Suppress("CAST_NEVER_SUCCEEDS")
internal actual fun canonicalPath(path: String): String = (path as NSString).stringByResolvingSymlinksInPath

internal actual fun fileSize(path: String): Long {
    val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return -1
    if (attributes[NSFileType] != NSFileTypeRegular) return -1
    return (attributes[NSFileSize] as? NSNumber)?.longLongValue ?: -1
}

internal actual fun isOutOfMemory(e: Throwable): Boolean = e is OutOfMemoryError
