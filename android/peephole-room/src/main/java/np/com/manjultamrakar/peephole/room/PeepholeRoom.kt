package np.com.manjultamrakar.peephole.room

import androidx.room.RoomDatabase
import np.com.manjultamrakar.peephole.Peephole
import java.io.File

/**
 * Lets the IDE use a Room database through Room itself. Without this the IDE still finds the database file,
 * but edits made there don't refresh the app's `Flow` / `LiveData` queries, and in-memory, encrypted and
 * `BundledSQLiteDriver` databases can't be (fully) inspected.
 *
 * ```
 * Room.databaseBuilder(context, AppDatabase::class.java, "app.db").build().also { PeepholeRoom.register(it) }
 * ```
 */
object PeepholeRoom {
    /** Registers [database], keeping a reference to it until [unregister]. Doesn't open it. */
    @JvmStatic
    @JvmOverloads
    fun register(database: RoomDatabase, name: String? = null) {
        Peephole.registerDatabase(RoomSource(database, name ?: defaultName(database)))
    }

    /** Call this (with the same [name]) before closing a database that the app is done with. */
    @JvmStatic
    @JvmOverloads
    fun unregister(database: RoomDatabase, name: String? = null) {
        Peephole.unregisterDatabase(name ?: defaultName(database))
    }

    /** The file name, or the class name when Room doesn't tell (in-memory databases and SQLite drivers). */
    private fun defaultName(database: RoomDatabase): String =
        database.openHelperOrNull()?.databaseName?.let { File(it).name }
            ?: database.javaClass.simpleName.removeSuffix("_Impl")
}
