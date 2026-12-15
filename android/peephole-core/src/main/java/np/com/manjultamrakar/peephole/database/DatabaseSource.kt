package np.com.manjultamrakar.peephole.database

/**
 * A database the IDE can inspect. SQLite files of the app are found automatically; implement this (and call
 * [np.com.manjultamrakar.peephole.Peephole.registerDatabase]) to expose one through a connection of your own.
 * For Room, use the `peephole-room` artifact.
 */
interface DatabaseSource {
    /** Shown in the IDE. Registering another source with the same name replaces this one. */
    val name: String

    /** How the database is accessed, e.g. `Room`. */
    val kind: String

    /** Absolute path of the database file, or null when it is in memory or not known yet. */
    val path: String?

    /** Why the database can't be edited, or null when it can. */
    val readOnlyReason: String? get() = null

    /** Why the database can't be opened, or null when it can. */
    val unavailableReason: String? get() = null

    /**
     * Runs [block] with a connection, on a background thread. For [AccessMode.WRITE] everything must happen
     * in one transaction that is rolled back when [block] throws.
     */
    fun <T> use(mode: AccessMode, block: (DatabaseSession) -> T): T
}

enum class AccessMode {
    READ,

    /** Modifications, in a transaction. */
    WRITE,

    /** Statements that can't run in a transaction, such as `VACUUM` or `PRAGMA`. */
    NO_TRANSACTION,
}

/** Arguments and values are `null`, [Long], [Double], [String] or [ByteArray]. */
interface DatabaseSession {
    /** Calls [onRow] for each row until it returns false. Returns the column names. */
    fun query(sql: String, args: List<Any?> = emptyList(), onRow: (List<Any?>) -> Boolean): List<String>

    /** Runs a statement that returns no rows. Returns the number of rows changed by an INSERT, UPDATE or DELETE. */
    fun execute(sql: String, args: List<Any?> = emptyList()): Int
}
