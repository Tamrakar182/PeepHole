package np.com.manjultamrakar.peephole.room

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import np.com.manjultamrakar.peephole.database.AccessMode
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@Entity(tableName = "items")
data class Item(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val score: Double?, val data: ByteArray?)

@Dao
interface ItemDao {
    @Query("SELECT name FROM items ORDER BY id")
    fun names(): Flow<List<String>>
}

@Database(entities = [Item::class], version = 1, exportSchema = false)
abstract class ItemDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
}

class RoomSourceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun cleanUp() {
        context.deleteDatabase(FILE)
    }

    @Test
    fun supportLibrary() = check(null)

    @Test
    fun androidDriver() = check(AndroidSQLiteDriver())

    @Test
    fun bundledDriver() = check(BundledSQLiteDriver())

    @Test
    fun inMemory() {
        val db = Room.inMemoryDatabaseBuilder(context, ItemDatabase::class.java).build()
        val source = RoomSource(db, "memory")
        source.use(AccessMode.WRITE) { it.execute("INSERT INTO items (name) VALUES ('a')") }
        assertNull(source.path)
        db.close()
    }

    private fun check(driver: SQLiteDriver?) {
        val db = Room.databaseBuilder(context, ItemDatabase::class.java, FILE)
            .apply { if (driver != null) setDriver(driver) }
            .build()
        try {
            val source = RoomSource(db, "test")
            if (driver == null) assertNull("listing must not open the database", source.path)

            runBlocking {
                // An edit from the IDE has to reach queries the app is observing.
                val updated = launch {
                    withTimeout(10_000) { db.items().names().first { it == listOf("it's", "b") } }
                }
                db.items().names().first()
                val changed = source.use(AccessMode.WRITE) {
                    it.execute(
                        "INSERT INTO items (name, score, data) VALUES (?, ?, ?), ('b', NULL, NULL)",
                        listOf("it's", 1.0, byteArrayOf(0, 1)),
                    )
                }
                assertEquals(2, changed)
                updated.join()
            }

            assertEquals(context.getDatabasePath(FILE).canonicalPath, java.io.File(source.path!!).canonicalPath)

            val rows = ArrayList<List<Any?>>()
            val columns = source.use(AccessMode.READ) { it.query("SELECT * FROM items WHERE id >= ?", listOf(1L)) { row -> rows.add(row) } }
            assertEquals(listOf("id", "name", "score", "data"), columns)
            assertEquals(listOf(1L, "it's", 1.0), rows[0].take(3))
            assertArrayEquals(byteArrayOf(0, 1), rows[0][3] as ByteArray)
            assertEquals(listOf(2L, "b", null, null), rows[1])

            assertThrows(Exception::class.java) {
                source.use(AccessMode.WRITE) {
                    it.execute("DELETE FROM items")
                    it.execute("DELETE FROM missing")
                }
            }
            var count = 0L
            source.use(AccessMode.READ) { it.query("SELECT COUNT(*) FROM items") { row -> count = row[0] as Long; true } }
            assertEquals("a failed write must be rolled back", 2L, count)

            var returned = 0
            source.use(AccessMode.NO_TRANSACTION) { s -> s.query("PRAGMA user_version") { returned++; true } }
            assertTrue(returned == 1)
            source.use(AccessMode.NO_TRANSACTION) { it.execute("VACUUM") }
        } finally {
            db.close()
        }
    }

    private companion object {
        const val FILE = "room-source-test.db"
    }
}
