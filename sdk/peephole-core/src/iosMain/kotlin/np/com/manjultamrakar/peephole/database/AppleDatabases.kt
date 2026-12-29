@file:OptIn(ExperimentalForeignApi::class)

package np.com.manjultamrakar.peephole.database

import kotlinx.cinterop.ExperimentalForeignApi
import np.com.manjultamrakar.peephole.platform.Lock
import np.com.manjultamrakar.peephole.platform.canonicalPath
import np.com.manjultamrakar.peephole.platform.fileSize
import platform.Foundation.NSDirectoryEnumerationSkipsHiddenFiles
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL

internal class AppleDatabases(private val home: String = NSHomeDirectory()) {
    private val lock = Lock()
    private val added = LinkedHashSet<String>()
    private val editors = HashMap<String, List<AppleStoreEditor>>()

    fun add(path: String) {
        lock.withLock { added += canonicalPath(path) }
    }

    fun add(path: String, editor: AppleStoreEditor) {
        add(path)
        lock.withLock { editors[canonicalPath(path)] = openEditors(canonicalPath(path)) + editor }
    }

    private fun openEditors(path: String) = editors[path].orEmpty().filter { it.isOpen }

    private fun source(name: String, path: String, content: Content, bundled: Boolean): DatabaseSource =
        if (content == Content.CORE_DATA) {
            CoreDataSource(name, path, lock.withLock { openEditors(path) }.lastOrNull())
        } else {
            AppleFileSource(name, path, content, bundled)
        }

    fun discover(): List<DatabaseSource> {
        val explicit = lock.withLock { added.toList() }.filter { fileSize(it) >= 0 }
        val found = (filesIn("$home/Documents") + filesIn("$home/Library", SYSTEM_FOLDERS)).filter { it !in explicit && looksLikeDatabase(it) }
        if (explicit.isEmpty() && found.isEmpty()) return emptyList()
        val bundled = SystemSQLite.appBundlesItsOwn
        val contents = explicit.associateWith { inspect(it, bundled) } +
            found.associateWith { inspect(it, bundled) }.filter { (path, content) -> content != Content.UNREADABLE || hasDatabaseExtension(path) }
        return contents.map { (path, content) -> source(shortestUniqueName(path, contents.keys), path, content, bundled) }
    }

    private fun filesIn(folder: String, skipped: Set<String> = emptySet()): List<String> {
        val files = NSFileManager.defaultManager.enumeratorAtURL(
            NSURL.fileURLWithPath(folder),
            includingPropertiesForKeys = null,
            options = NSDirectoryEnumerationSkipsHiddenFiles,
            errorHandler = null,
        ) ?: return emptyList()
        val out = ArrayList<String>()
        while (true) {
            val url = files.nextObject() as? NSURL ?: break
            if (files.level.toInt() == 1 && url.lastPathComponent in skipped) {
                files.skipDescendants()
            } else {
                url.path?.let { out += canonicalPath(it) }
            }
        }
        return out
    }

    private fun looksLikeDatabase(path: String): Boolean {
        if (SIDE_FILES.any { path.endsWith(it) }) return false
        val size = fileSize(path)
        return size > 0 && size % SMALLEST_PAGE == 0L
    }

    private fun hasDatabaseExtension(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in EXTENSIONS

    private fun inspect(path: String, bundled: Boolean): Content = try {
        SystemSQLite.connect(path, readOnly = bundled) { db ->
            var managed = false
            db.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'Z_METADATA'") {
                managed = true
                false
            }
            if (managed) Content.CORE_DATA else Content.SQLITE
        }
    } catch (e: SQLiteException) {
        if (e.code == SystemSQLite.NOT_A_DATABASE) Content.UNREADABLE else Content.SQLITE
    }

    private fun shortestUniqueName(path: String, all: Set<String>): String {
        val parts = path.trim('/').split('/')
        return (1..parts.size).map { parts.takeLast(it).joinToString("/") }
            .firstOrNull { name -> all.count { it.endsWith("/$name") } == 1 } ?: path
    }

    private companion object {
        const val SMALLEST_PAGE = 512L
        val SIDE_FILES = listOf("-journal", "-wal", "-shm")
        val EXTENSIONS = setOf("db", "db3", "sqlite", "sqlite3", "sqlitedb", "store")
        val SYSTEM_FOLDERS = setOf("Caches", "Cookies", "HTTPStorages", "Preferences", "Saved Application State", "SplashBoard", "WebKit")
    }
}

internal enum class Content { SQLITE, CORE_DATA, UNREADABLE }

private class AppleFileSource(
    override val name: String,
    override val path: String,
    private val content: Content,
    private val bundledSQLite: Boolean,
) : DatabaseSource {
    override val kind: String get() = "SQLite file"

    override val readOnlyReason: String?
        get() = "This app bundles its own SQLite, so editing the file here could corrupt it.".takeIf { bundledSQLite }

    override val unavailableReason: String? get() = "Encrypted or not a SQLite database.".takeIf { content == Content.UNREADABLE }

    override fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T {
        unavailableReason?.let { throw IllegalStateException(it) }
        return SystemSQLite.connect(path, readOnly = bundledSQLite) { db ->
            if (readOnlyReason != null) db.execute("PRAGMA query_only = 1")
            if (mode == AccessMode.WRITE) db.transaction { block(db) } else block(db)
        }
    }
}
