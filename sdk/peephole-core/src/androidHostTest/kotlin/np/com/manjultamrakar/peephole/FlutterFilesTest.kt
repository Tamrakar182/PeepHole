package np.com.manjultamrakar.peephole

import np.com.manjultamrakar.peephole.database.SQLiteFileSource
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlutterFilesTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun findsDatabasesOfFlutterPackages() {
        val files = File(dir.root, "files").apply { mkdir() }
        createDatabase(File(files, "native.db"))
        assertEquals(emptyList(), SQLiteFileSource.flutterFiles(dir.root), "not a Flutter app")

        val documents = File(dir.root, "app_flutter").apply { mkdir() }
        createDatabase(File(documents, "drift.sqlite"))
        File(documents, "drift.sqlite-wal").writeText("SQLite format 3\u0000")
        File(documents, "notes.txt").writeText("hello")
        File(documents, "flutter_assets").mkdir()
        val found = SQLiteFileSource.flutterFiles(dir.root)
        assertEquals(listOf("drift.sqlite", "native.db"), found.map { it.name })
        assertTrue(found.all { it.readOnlyReason != null })
    }

    private fun createDatabase(file: File) = DriverManager.getConnection("jdbc:sqlite:$file").use {
        it.createStatement().execute("CREATE TABLE a (b)")
        Unit
    }
}
