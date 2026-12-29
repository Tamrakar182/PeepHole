package np.com.manjultamrakar.peephole.database

internal interface RowEditor {
    val sqlReadOnlyReason: String

    fun update(table: String, id: Long, column: String, value: Any?)

    fun delete(table: String, ids: List<Long>): Int
}
