package np.com.manjultamrakar.peephole.engine.model

import np.com.manjultamrakar.peephole.protocol.Throttle

enum class NetworkSpeed(val label: String, val details: String, val throttle: Throttle) {
    FULL("No throttling", "", Throttle.NONE),
    FAST_4G("Fast 4G", "8 Mbps, 165 ms", Throttle(latencyMs = 165, downloadKbps = 8_100, uploadKbps = 1_350)),
    SLOW_4G("Slow 4G", "1.4 Mbps, 560 ms", Throttle(latencyMs = 560, downloadKbps = 1_440, uploadKbps = 675)),
    SLOW_3G("3G", "400 kbps, 2 s", Throttle(latencyMs = 2_000, downloadKbps = 400, uploadKbps = 400)),
    SLOW_2G("2G", "120 kbps, 3 s", Throttle(latencyMs = 3_000, downloadKbps = 120, uploadKbps = 60)),
    OFFLINE("Offline", "calls fail", Throttle(offline = true)),
}
