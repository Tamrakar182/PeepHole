package np.com.manjultamrakar.peephole.database

import android.database.Cursor

/** Reads a cursor the way [DatabaseSession.query] requires, then closes it. */
fun Cursor.forEachRow(onRow: (List<Any?>) -> Boolean): List<String> = use { c ->
    val count = c.columnCount
    while (c.moveToNext()) {
        val row = List(count) { i ->
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                else -> c.getString(i)
            }
        }
        if (!onRow(row)) break
    }
    c.columnNames.toList()
}
