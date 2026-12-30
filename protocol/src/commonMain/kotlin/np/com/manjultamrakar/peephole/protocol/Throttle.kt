package np.com.manjultamrakar.peephole.protocol

const val FEATURE_THROTTLING = "throttling"

data class Throttle(
    val latencyMs: Long = 0,
    val downloadKbps: Long = 0,
    val uploadKbps: Long = 0,
    val offline: Boolean = false,
) {
    val isActive: Boolean get() = this != NONE

    companion object {
        val NONE = Throttle()
    }
}

object ThrottleCodec {
    const val TYPE = "throttle"

    fun encode(throttle: Throttle): String = Json.stringify(
        linkedMapOf(
            "t" to TYPE,
            "latencyMs" to throttle.latencyMs,
            "downloadKbps" to throttle.downloadKbps,
            "uploadKbps" to throttle.uploadKbps,
            "offline" to throttle.offline,
        ),
    )

    fun decode(line: String): Throttle? {
        val m = Json.parseOrNull(line) as? Map<*, *> ?: return null
        if (m["t"] != TYPE) return null
        fun number(key: String) = (m[key] as? Number)?.toLong()?.coerceAtLeast(0) ?: 0
        return Throttle(number("latencyMs"), number("downloadKbps"), number("uploadKbps"), m["offline"] == true)
    }
}
