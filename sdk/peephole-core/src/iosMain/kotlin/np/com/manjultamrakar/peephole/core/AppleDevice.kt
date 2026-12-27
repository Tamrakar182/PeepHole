package np.com.manjultamrakar.peephole.core

import np.com.manjultamrakar.peephole.protocol.DeviceInfo
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIDevice

internal object AppleDevice {
    private val environment = NSProcessInfo.processInfo.environment

    val isSimulator: Boolean = environment["SIMULATOR_UDID"] != null

    fun info(): DeviceInfo {
        val device = UIDevice.currentDevice
        val name = environment["SIMULATOR_DEVICE_NAME"] as? String ?: device.name
        return DeviceInfo(
            id = environment["SIMULATOR_UDID"] as? String ?: stored("device-id"),
            name = "$name · ${device.systemName} ${device.systemVersion}",
            key = stored("device-key"),
        )
    }

    private fun stored(name: String): String {
        val key = "np.com.manjultamrakar.peephole.$name"
        val defaults = NSUserDefaults.standardUserDefaults
        return defaults.stringForKey(key) ?: NSUUID().UUIDString.also { defaults.setObject(it, key) }
    }
}
