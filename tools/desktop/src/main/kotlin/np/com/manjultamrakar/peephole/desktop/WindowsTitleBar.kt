package np.com.manjultamrakar.peephole.desktop

import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.ptr.IntByReference
import java.awt.Window

internal object WindowsTitleBar {
    private const val USE_IMMERSIVE_DARK_MODE = 20
    private val setAttribute = NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute")

    fun setDark(window: Window, dark: Boolean) {
        setAttribute.invokeInt(arrayOf(Native.getWindowPointer(window), USE_IMMERSIVE_DARK_MODE, IntByReference(if (dark) 1 else 0), Int.SIZE_BYTES))
    }
}
