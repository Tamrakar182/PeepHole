package np.com.manjultamrakar.peephole.room

import androidx.room.RoomDatabase

/** No-op variant for release builds. */
object PeepholeRoom {
    @JvmStatic
    @JvmOverloads
    fun register(database: RoomDatabase, name: String? = null) = Unit

    @JvmStatic
    @JvmOverloads
    fun unregister(database: RoomDatabase, name: String? = null) = Unit
}
