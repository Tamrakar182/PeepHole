package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure
import java.awt.Window

@Composable
fun MacTitleBar(content: @Composable () -> Unit) = Box(
    Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Press || !event.buttons.isPrimaryPressed || event.changes.any { it.isConsumed }) continue
                when (event.awtEventOrNull?.clickCount) {
                    1 -> MacWindow.drag()
                    2 -> MacWindow.titleBarDoubleClicked()
                }
            }
        }
    },
) { content() }

internal object MacWindow {
    private const val LEFT_MOUSE_DOWN = 1L
    private const val LEFT_MOUSE_DRAGGED = 6L
    private const val LEFT_MOUSE_DOWN_MASK = 1L shl 1
    private const val SYSTEM_STRIP_HEIGHT = 28
    private const val WINDOW_BUTTONS_WIDTH = 80
    private const val GLOBAL_BLOCK = 1 shl 28
    private const val BLOCK_SIZE = 32L

    private fun interface Work : Callback {
        fun invoke(context: Pointer?)
    }

    private fun interface EventFilter : Callback {
        fun invoke(block: Pointer, event: Pointer): Pointer?
    }

    @Structure.FieldOrder("x", "y")
    class Location : Structure(), Structure.ByValue {
        @JvmField var x = 0.0
        @JvmField var y = 0.0
    }

    private val system = NativeLibrary.getInstance("System")
    private val objc = NativeLibrary.getInstance("objc")
    private val send = objc.getFunction("objc_msgSend")
    private val mainQueue = system.getGlobalVariableAddress("_dispatch_main_q")
    private val dispatch = system.getFunction("dispatch_async_f")
    private val dragWork = Work { dragNow() }
    private val doubleClickWork = Work { doubleClickNow() }

    @Volatile
    private var stripWindow: Window? = null
    private lateinit var blockDescriptor: Memory
    private val stripFilter = EventFilter { _, event -> if (isStripDoubleClick(event)) null.also { doubleClickNow() } else event }
    private val stripBlock = blockOf(stripFilter)
    private val watchStripWork = Work {
        type("NSEvent").get("addLocalMonitorForEventsMatchingMask:handler:", LEFT_MOUSE_DOWN_MASK, stripBlock)
    }

    fun watchSystemStrip(window: Window) {
        val watching = stripWindow != null
        stripWindow = window
        if (!watching) onMainThread(watchStripWork)
    }

    private fun isStripDoubleClick(event: Pointer): Boolean {
        val window = stripWindow ?: return false
        if (event.number("clickCount") != 2L || event.get("window")?.flag("titlebarAppearsTransparent") != true) return false
        val location = send.invoke(Location::class.java, arrayOf(event, selector("locationInWindow"))) as Location
        return location.x > WINDOW_BUTTONS_WIDTH && location.y >= window.height - SYSTEM_STRIP_HEIGHT
    }

    private fun blockOf(filter: EventFilter): Pointer {
        val pointer = Native.POINTER_SIZE.toLong()
        val descriptor = Memory(2 * pointer).apply {
            setLong(0, 0)
            setLong(pointer, BLOCK_SIZE)
        }
        blockDescriptor = descriptor
        return Memory(BLOCK_SIZE).apply {
            setPointer(0, system.getGlobalVariableAddress("_NSConcreteGlobalBlock"))
            setInt(8, GLOBAL_BLOCK)
            setInt(12, 0)
            setPointer(16, CallbackReference.getFunctionPointer(filter))
            setPointer(24, descriptor)
        }
    }

    fun drag() = onMainThread(dragWork)

    fun titleBarDoubleClicked() = onMainThread(doubleClickWork)

    private fun onMainThread(work: Work) = dispatch.invokeVoid(arrayOf(mainQueue, null, work))

    private fun dragNow() {
        val event = app().get("currentEvent") ?: return
        if (event.number("type") != LEFT_MOUSE_DOWN && event.number("type") != LEFT_MOUSE_DRAGGED) return
        event.get("window")?.call("performWindowDragWithEvent:", event)
    }

    private fun doubleClickNow() {
        val window = mainWindow() ?: return
        when (doubleClickAction()) {
            "None" -> Unit
            "Minimize" -> window.call("performMiniaturize:", null)
            else -> window.call("performZoom:", null)
        }
    }

    private fun mainWindow(): Pointer? {
        val windows = app().get("windows") ?: return null
        return (0 until windows.number("count")).firstNotNullOfOrNull { index ->
            windows.get("objectAtIndex:", index)?.takeIf { it.flag("titlebarAppearsTransparent") }
        }
    }

    private fun doubleClickAction(): String? {
        val key = type("NSString").get("stringWithUTF8String:", "AppleActionOnDoubleClick")
        return type("NSUserDefaults").get("standardUserDefaults")?.get("stringForKey:", key)?.get("UTF8String")?.getString(0, "UTF-8")
    }

    private fun app() = type("NSApplication").get("sharedApplication")!!

    private fun type(name: String): Pointer = objc.getFunction("objc_getClass").invokePointer(arrayOf(name))

    private fun selector(name: String): Pointer = objc.getFunction("sel_registerName").invokePointer(arrayOf(name))

    private fun Pointer.get(message: String, vararg args: Any?): Pointer? = send.invokePointer(arrayOf(this, selector(message), *args))

    private fun Pointer.number(message: String): Long = send.invokeLong(arrayOf(this, selector(message)))

    private fun Pointer.flag(message: String): Boolean = send.invokeInt(arrayOf(this, selector(message))) and 0xff != 0

    private fun Pointer.call(message: String, vararg args: Any?) = send.invokeVoid(arrayOf(this, selector(message), *args))
}
