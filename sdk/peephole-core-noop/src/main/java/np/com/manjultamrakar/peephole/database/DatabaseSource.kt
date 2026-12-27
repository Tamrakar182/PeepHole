package np.com.manjultamrakar.peephole.database

/** A database the IDE can inspect. SQLite files are found automatically; for Room use `peephole-room`. */
interface DatabaseSource {
    /** Shown in the IDE. Registering another source with the same name replaces this one. */
    val name: String

    /** How the database is accessed, e.g. `Room`. */
    val kind: String

    /** Null when in memory or not known yet. */
    val path: String?

    /** Why the database can't be edited, or null when it can. */
    val readOnlyReason: String? get() = null

    /** Why the database can't be opened, or null when it can. */
    val unavailableReason: String? get() = null

    /** Runs [block] on a background thread. [AccessMode.WRITE] needs one transaction, rolled back if [block] throws. */
    fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T
}

enum class AccessMode {
    READ,

    WRITE,

    /** Statements that can't run in a transaction, such as `VACUUM` or `PRAGMA`. */
    NO_TRANSACTION,
}

/** Values are `null`, [Long], [Double], [String] or [ByteArray]. */
interface DatabaseSession {
    /** Calls [onRow] until it returns false. Returns the column names. */
    fun query(sql: String, args: List<Any?> = emptyList(), onRow: (List<Any?>) -> Boolean): List<String>

    /** Runs a statement that returns no rows. Returns the number of rows changed by an INSERT, UPDATE or DELETE. */
    fun execute(sql: String, args: List<Any?> = emptyList()): Int
}
