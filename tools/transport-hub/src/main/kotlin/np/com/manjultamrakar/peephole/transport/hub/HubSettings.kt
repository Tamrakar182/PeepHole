package np.com.manjultamrakar.peephole.transport.hub

import java.io.File
import java.io.IOException
import java.security.MessageDigest

class HubSettings(private val dir: File = File(System.getProperty("user.home"), ".peephole")) {
    private val wifi get() = File(dir, "wifi-enabled")
    private val approved get() = File(dir, "approved-devices")

    var wifiEnabled: Boolean
        get() = wifi.exists()
        set(value) {
            if (value) {
                dir.mkdirs()
                wifi.writeText("")
            } else {
                wifi.delete()
            }
        }

    fun isApproved(key: String): Boolean = try {
        hash(key) in approved.readLines()
    } catch (_: IOException) {
        false
    }

    fun approve(key: String) {
        if (isApproved(key)) return
        dir.mkdirs()
        approved.appendText(hash(key) + "\n")
    }

    private fun hash(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
}
