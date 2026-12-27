package np.com.manjultamrakar.peephole.platform

internal expect class Lock() {
    fun <T> withLock(block: () -> T): T
}

internal expect fun currentTimeMillis(): Long

internal expect fun logLine(tag: String, line: String)

internal expect fun gunzip(bytes: ByteArray, maxBytes: Long): Pair<ByteArray, Boolean>?

internal expect fun decodeText(bytes: ByteArray, charset: String?, strict: Boolean): String?

internal expect fun canonicalPath(path: String): String

internal expect fun fileSize(path: String): Long

internal expect fun isOutOfMemory(e: Throwable): Boolean
