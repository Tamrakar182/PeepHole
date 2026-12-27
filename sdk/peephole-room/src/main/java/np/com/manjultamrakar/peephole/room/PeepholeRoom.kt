package np.com.manjultamrakar.peephole.room

import androidx.room.RoomDatabase
import np.com.manjultamrakar.peephole.Peephole
import java.io.File

/** Lets the IDE edit a Room database through Room, so `Flow` and `LiveData` queries refresh. */
object PeepholeRoom {
    /** Keeps a reference to [database] until [unregister]. */
    @JvmStatic
    @JvmOverloads
    fun register(database: RoomDatabase, name: String? = null) {
        Peephole.registerDatabase(RoomSource(database, name ?: defaultName(database)))
    }

    /** Call it with the same [name] before closing the database. */
    @JvmStatic
    @JvmOverloads
    fun unregister(database: RoomDatabase, name: String? = null) {
        Peephole.unregisterDatabase(name ?: defaultName(database))
    }

    private fun defaultName(database: RoomDatabase): String =
        database.openHelperOrNull()?.databaseName?.let { File(it).name }
            ?: database.javaClass.simpleName.removeSuffix("_Impl")
}
