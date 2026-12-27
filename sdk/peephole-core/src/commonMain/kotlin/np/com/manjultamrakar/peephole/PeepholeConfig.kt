package np.com.manjultamrakar.peephole

import kotlin.jvm.JvmOverloads

/** Inspector settings. Change them with [Peephole.config] or [Peephole.init]. */
data class PeepholeConfig @JvmOverloads constructor(
    /** Master switch. When false nothing is captured. */
    val enabled: Boolean = true,
    /** Also logs a summary of every call to logcat. */
    val logToLogcat: Boolean = false,
    val logcatTag: String = "Peephole",
    /** Bytes captured of each request or response body. */
    val maxBodyBytes: Long = 256L * 1024,
    /** Max bytes of each WebSocket message that are captured. */
    val maxFrameBytes: Long = 64L * 1024,
    /** Headers whose values are hidden, case-insensitive. */
    val redactHeaders: Set<String> = setOf("Authorization", "Proxy-Authorization", "Cookie", "Set-Cookie"),
    /** Recent events kept and replayed when the IDE connects. */
    val bufferSize: Int = 1000,
    /** Lets the IDE browse and edit the app's SQLite / Room databases. */
    val inspectDatabases: Boolean = true,
)
