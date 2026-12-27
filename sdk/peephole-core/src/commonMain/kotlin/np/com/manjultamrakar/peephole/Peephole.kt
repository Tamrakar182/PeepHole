package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.database.DatabaseSource
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import kotlin.jvm.JvmStatic

/** Captures events and streams them to the connected tools. */
expect object Peephole {
    @JvmStatic
    var config: PeepholeConfig

    @JvmStatic
    val isEnabled: Boolean

    /** Unique id for a call / WebSocket within this process. */
    @JvmStatic
    fun newId(): String

    /** Observes every captured event in this process. */
    @JvmStatic
    fun addEventListener(listener: (InspectorEvent) -> Unit)

    @JvmStatic
    fun removeEventListener(listener: (InspectorEvent) -> Unit)

    /** Clears the replay buffer. */
    @JvmStatic
    fun clear()

    /** Records an event. Used by the client integrations. */
    @JvmStatic
    fun emit(event: InspectorEvent)

    /** Exposes a database through the app's own connection. */
    @JvmStatic
    fun registerDatabase(source: DatabaseSource)

    @JvmStatic
    fun unregisterDatabase(name: String)
}
