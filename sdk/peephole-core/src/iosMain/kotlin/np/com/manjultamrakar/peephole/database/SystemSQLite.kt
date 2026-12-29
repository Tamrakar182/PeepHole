@file:OptIn(ExperimentalForeignApi::class)

package np.com.manjultamrakar.peephole.database

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSBundle
import platform.posix.RTLD_FIRST
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_NOLOAD
import platform.posix.dlclose
import platform.posix.dlopen
import platform.posix.dlsym

private typealias Handle = COpaquePointer

internal class SQLiteException(val code: Int, message: String) : Exception(message)

internal object SystemSQLite {
    const val NOT_A_DATABASE = 26
    private const val OK = 0
    private const val ROW = 100
    private const val DONE = 101
    private const val OPEN_READONLY = 0x1
    private const val OPEN_READWRITE = 0x2
    private const val OPEN_FULL_MUTEX = 0x10000
    private const val INTEGER = 1
    private const val REAL = 2
    private const val TEXT = 3
    private const val BLOB = 4
    private const val BUSY_TIMEOUT_MS = 2500

    private val library = dlopen("/usr/lib/libsqlite3.dylib", RTLD_LAZY) ?: error("SQLite isn't available on this device")

    private val openV2 = function<(CPointer<ByteVar>, CPointer<COpaquePointerVar>, Int, CPointer<ByteVar>?) -> Int>("sqlite3_open_v2")
    private val close = function<(Handle?) -> Int>("sqlite3_close_v2")
    private val busyTimeout = function<(Handle, Int) -> Int>("sqlite3_busy_timeout")
    private val errorMessage = function<(Handle?) -> CPointer<ByteVar>?>("sqlite3_errmsg")
    private val prepare =
        function<(Handle, CPointer<ByteVar>, Int, CPointer<COpaquePointerVar>, CPointer<CPointerVar<ByteVar>>?) -> Int>("sqlite3_prepare_v2")
    private val step = function<(Handle) -> Int>("sqlite3_step")
    private val finalize = function<(Handle) -> Int>("sqlite3_finalize")
    private val changes = function<(Handle) -> Int>("sqlite3_changes")
    private val bindNull = function<(Handle, Int) -> Int>("sqlite3_bind_null")
    private val bindLong = function<(Handle, Int, Long) -> Int>("sqlite3_bind_int64")
    private val bindDouble = function<(Handle, Int, Double) -> Int>("sqlite3_bind_double")
    private val bindText = function<(Handle, Int, CPointer<ByteVar>, Int, COpaquePointer?) -> Int>("sqlite3_bind_text")
    private val bindBlob = function<(Handle, Int, CPointer<ByteVar>, Int, COpaquePointer?) -> Int>("sqlite3_bind_blob")
    private val columnCount = function<(Handle) -> Int>("sqlite3_column_count")
    private val columnName = function<(Handle, Int) -> CPointer<ByteVar>?>("sqlite3_column_name")
    private val columnType = function<(Handle, Int) -> Int>("sqlite3_column_type")
    private val columnLong = function<(Handle, Int) -> Long>("sqlite3_column_int64")
    private val columnDouble = function<(Handle, Int) -> Double>("sqlite3_column_double")
    private val columnText = function<(Handle, Int) -> CPointer<ByteVar>?>("sqlite3_column_text")
    private val columnBlob = function<(Handle, Int) -> CPointer<ByteVar>?>("sqlite3_column_blob")
    private val columnBytes = function<(Handle, Int) -> Int>("sqlite3_column_bytes")
    private val copyValue: COpaquePointer? = (-1L).toCPointer<ByteVar>()

    val appBundlesItsOwn: Boolean get() {
        val count = dlsym(library, "_dyld_image_count")?.reinterpret<CFunction<() -> UInt>>() ?: return false
        val nameOf = dlsym(library, "_dyld_get_image_name")?.reinterpret<CFunction<(UInt) -> CPointer<ByteVar>?>>() ?: return false
        val app = "/" + NSBundle.mainBundle.bundlePath.substringAfterLast('/') + "/"
        return (0u until count()).any { index ->
            val image = nameOf(index)?.toKString()
            image != null && app in image && definesSQLite(image)
        }
    }

    private fun definesSQLite(image: String): Boolean {
        val handle = dlopen(image, RTLD_LAZY or RTLD_NOLOAD or RTLD_FIRST) ?: return false
        return try {
            dlsym(handle, "sqlite3_open_v2") != null
        } finally {
            dlclose(handle)
        }
    }

    fun <T> connect(path: String, readOnly: Boolean, block: (Connection) -> T): T = memScoped {
        val out = alloc<COpaquePointerVar>()
        val mode = if (readOnly) OPEN_READONLY else OPEN_READWRITE
        val status = openV2(path.cstr.getPointer(this), out.ptr, mode or OPEN_FULL_MUTEX, null)
        val db = out.value
        try {
            if (status != OK || db == null) throw SQLiteException(status, errorMessage(db)?.toKString() ?: "The database can't be opened")
            busyTimeout(db, BUSY_TIMEOUT_MS)
            block(Connection(db))
        } finally {
            close(db)
        }
    }

    private inline fun <reified F : Function<*>> function(name: String): CPointer<CFunction<F>> =
        dlsym(library, name)?.reinterpret() ?: error("SQLite has no $name")

    class Connection(private val db: Handle) : DatabaseSession {
        override fun query(sql: String, args: List<Any?>, onRow: (List<Any?>) -> Boolean): List<String> = statement(sql, args) { statement ->
            val names = List(columnCount(statement)) { columnName(statement, it)?.toKString().orEmpty() }
            while (advance(statement)) {
                if (!onRow(names.indices.map { value(statement, it) })) break
            }
            names
        }

        override fun execute(sql: String, args: List<Any?>): Int = statement(sql, args) { statement ->
            while (advance(statement)) Unit
            changes(db)
        }

        fun <T> transaction(block: () -> T): T {
            execute("BEGIN IMMEDIATE")
            try {
                return block().also { execute("COMMIT") }
            } catch (e: Throwable) {
                runCatching { execute("ROLLBACK") }
                throw e
            }
        }

        private fun <T> statement(sql: String, args: List<Any?>, block: (Handle) -> T): T = memScoped {
            val out = alloc<COpaquePointerVar>()
            check(prepare(db, sql.cstr.getPointer(this), -1, out.ptr, null))
            val statement = out.value ?: throw SQLiteException(OK, "Nothing to run")
            try {
                args.forEachIndexed { i, arg -> check(bind(statement, i + 1, arg)) }
                block(statement)
            } finally {
                finalize(statement)
            }
        }

        private fun advance(statement: Handle): Boolean = when (val status = step(statement)) {
            ROW -> true
            DONE -> false
            else -> fail(status)
        }

        private fun bind(statement: Handle, index: Int, arg: Any?): Int = when (arg) {
            null -> bindNull(statement, index)
            is Long -> bindLong(statement, index, arg)
            is Double -> bindDouble(statement, index, arg)
            is ByteArray -> arg.withPointer { bindBlob(statement, index, it, arg.size, copyValue) }
            else -> arg.toString().encodeToByteArray().let { text ->
                text.withPointer { bindText(statement, index, it, text.size, copyValue) }
            }
        }

        private fun <T> ByteArray.withPointer(block: (CPointer<ByteVar>) -> T): T =
            (if (isEmpty()) ByteArray(1) else this).usePinned { block(it.addressOf(0)) }

        private fun value(statement: Handle, index: Int): Any? = when (columnType(statement, index)) {
            INTEGER -> columnLong(statement, index)
            REAL -> columnDouble(statement, index)
            TEXT -> bytes(statement, index, columnText(statement, index)).decodeToString()
            BLOB -> bytes(statement, index, columnBlob(statement, index))
            else -> null
        }

        private fun bytes(statement: Handle, index: Int, start: CPointer<ByteVar>?): ByteArray =
            start?.readBytes(columnBytes(statement, index)) ?: ByteArray(0)

        private fun check(status: Int) {
            if (status != OK) fail(status)
        }

        private fun fail(status: Int): Nothing =
            throw SQLiteException(status, errorMessage(db)?.toKString() ?: "SQLite error $status")
    }
}
