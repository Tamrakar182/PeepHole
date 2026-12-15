package np.com.manjultamrakar.peephole.room

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import np.com.manjultamrakar.peephole.database.AccessMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rows the app committed but SQLite hasn't checkpointed yet live only in the -wal file. Peephole must still see them. */
class WalVisibilityTest {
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

    private fun check(driver: SQLiteDriver?) {
        val db = Room.databaseBuilder(context, ItemDatabase::class.java, FILE)
            .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .apply { if (driver != null) setDriver(driver) }
            .build()
        try {
            // The app's own writes, with automatic checkpoints off so nothing reaches the main file.
            val helper = db.openHelperOrNull()
            if (helper != null) {
                val w = helper.writableDatabase
                w.query("PRAGMA wal_autocheckpoint=0").close()
                repeat(ROWS) { w.execSQL("INSERT INTO items (name) VALUES ('row $it')") }
            } else {
                runBlocking {
                    db.useWriterConnection { c ->
                        c.usePrepared("PRAGMA wal_autocheckpoint=0") { it.step() }
                        repeat(ROWS) { i -> c.usePrepared("INSERT INTO items (name) VALUES ('row $i')") { it.step() } }
                    }
                }
            }

            val main = context.getDatabasePath(FILE)
            val wal = File(main.path + "-wal")
            assertTrue("the writes must still be in the WAL", wal.length() > 0)
            assertEquals("a copy of only the .db file must be stale", 0L, countInCopyOf(main))

            var count = -1L
            RoomSource(db, "test").use(AccessMode.READ) { it.query("SELECT COUNT(*) FROM items") { row -> count = row[0] as Long; true } }
            assertEquals(ROWS.toLong(), count)
        } finally {
            db.close()
        }
    }

    /** What a tool that pulls only the .db file would see. */
    private fun countInCopyOf(main: File): Long {
        val copy = File(context.cacheDir, "wal-copy.db").also { it.delete() }
        main.copyTo(copy)
        return try {
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { c ->
                val hasTable = c.rawQuery("SELECT 1 FROM sqlite_master WHERE name = 'items'", null).use { it.moveToFirst() }
                if (!hasTable) 0L else c.rawQuery("SELECT COUNT(*) FROM items", null).use { it.moveToFirst(); it.getLong(0) }
            }
        } finally {
            listOf("", "-wal", "-shm", "-journal").forEach { File(copy.path + it).delete() }
        }
    }

    private companion object {
        const val FILE = "wal-visibility-test.db"
        const val ROWS = 5
    }
}
