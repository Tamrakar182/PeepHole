package np.com.manjultamrakar.peephole.transport.adb

import java.io.File
import java.util.Properties

object AdbLocator {
    private val osName = System.getProperty("os.name").orEmpty().lowercase()
    private val isWindows = osName.startsWith("windows")
    private val isMac = osName.startsWith("mac")

    fun find(explicitPath: String? = null, preferredSdk: () -> File? = { null }, projectDir: File? = null): File? {
        explicitPath?.takeIf { it.isNotBlank() }?.let { path ->
            val f = File(path)
            return if (f.isDirectory) adbIn(f) ?: adbInSdk(f) else f.takeIf { it.canExecute() }
        }
        preferredSdk()?.let { adbInSdk(it) }?.let { return it }
        for (env in listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            System.getenv(env)?.let { adbInSdk(File(it)) }?.let { return it }
        }
        projectDir?.let { localPropertiesSdk(it) }?.let { adbInSdk(it) }?.let { return it }
        val home = System.getProperty("user.home")
        val defaults = when {
            isMac -> listOf("$home/Library/Android/sdk")
            isWindows -> listOfNotNull(System.getenv("LOCALAPPDATA")?.let { "$it\\Android\\Sdk" })
            else -> listOf("$home/Android/Sdk", "$home/Android/sdk")
        }
        defaults.firstNotNullOfOrNull { adbInSdk(File(it)) }?.let { return it }
        return System.getenv("PATH")?.split(File.pathSeparator)?.firstNotNullOfOrNull { adbIn(File(it)) }
    }

    private fun adbInSdk(sdk: File): File? = adbIn(File(sdk, "platform-tools"))

    private fun adbIn(dir: File): File? {
        val f = File(dir, if (isWindows) "adb.exe" else "adb")
        return f.takeIf { it.isFile && it.canExecute() }
    }

    private fun localPropertiesSdk(projectDir: File): File? = try {
        val file = File(projectDir, "local.properties")
        if (!file.isFile) null else {
            val props = Properties()
            file.inputStream().use { props.load(it) }
            props.getProperty("sdk.dir")?.let { File(it) }
        }
    } catch (_: Exception) {
        null
    }
}
