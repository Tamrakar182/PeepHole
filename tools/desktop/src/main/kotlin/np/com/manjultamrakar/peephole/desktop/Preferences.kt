package np.com.manjultamrakar.peephole.desktop

import java.io.File
import java.io.IOException
import java.util.Properties

class Preferences(private val file: File = File(System.getProperty("user.home"), ".peephole/desktop.properties")) {
    private val values = Properties()

    init {
        try {
            if (file.isFile) file.inputStream().use(values::load)
        } catch (_: IOException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    var adbPath: String by Value("adbPath")
    var lastSerial: String by Value("lastSerial")
    var lastProcess: String by Value("lastProcess")
    var theme: String by Value("theme")
    var windowSize: String by Value("windowSize")

    private inner class Value(private val key: String) {
        operator fun getValue(thisRef: Any?, property: Any?): String = values.getProperty(key, "")
        operator fun setValue(thisRef: Any?, property: Any?, value: String) {
            if (values.getProperty(key, "") == value) return
            values.setProperty(key, value)
            try {
                file.parentFile?.mkdirs()
                file.outputStream().use { values.store(it, null) }
            } catch (_: IOException) {
            }
        }
    }
}
