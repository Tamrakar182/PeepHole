package np.com.manjultamrakar.peephole

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import np.com.manjultamrakar.peephole.database.DatabaseInspector
import np.com.manjultamrakar.peephole.database.SQLiteFileSource
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** An unregistered database: Peephole opens the file itself while the app holds uncheckpointed WAL writes. */
class WalVisibilityFileTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val inspector = DatabaseInspector { SQLiteFileSource.discover(context) }

    @After
    fun cleanUp() {
        context.deleteDatabase(FILE)
    }

    @Test
    fun seesRowsThatAreOnlyInTheWal() {
        context.openOrCreateDatabase(FILE, Context.MODE_ENABLE_WRITE_AHEAD_LOGGING, null).use { app ->
            app.rawQuery("PRAGMA wal_autocheckpoint=0", null).close()
            app.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY, v)")
            repeat(5) { app.execSQL("INSERT INTO t (v) VALUES ($it)") }
            assertTrue(File(context.getDatabasePath(FILE).path + "-wal").length() > 0)

            val rows = (inspector.handle(DbRequest.Rows(FILE, "t", 0, 10)) as DbResult.Rows).rows
            assertEquals(5, rows.size)

            // A later commit by the app shows up on the next read.
            app.execSQL("INSERT INTO t (v) VALUES (99)")
            assertEquals(6, (inspector.handle(DbRequest.Rows(FILE, "t", 0, 10)) as DbResult.Rows).rows.size)
        }
    }

    private companion object {
        const val FILE = "wal-visibility-file-test.db"
    }
}
