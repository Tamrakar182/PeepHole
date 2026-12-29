package np.com.manjultamrakar.peephole.database

/** Used by the `Peephole` Swift package. Not for direct use. */
interface AppleStoreEditor {
    val isOpen: Boolean

    val readOnlyReason: String?

    fun update(row: AppleStoreRow, column: String, value: Any?): String?

    fun delete(rows: List<AppleStoreRow>): String?
}

/** Used by the `Peephole` Swift package. Not for direct use. */
class AppleStoreRow(val entity: String, val id: Long)
