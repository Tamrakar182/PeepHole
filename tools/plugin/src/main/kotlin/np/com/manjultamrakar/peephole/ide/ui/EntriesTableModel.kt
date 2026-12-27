package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.ui.ColoredTableCellRenderer
import com.intellij.ui.SimpleTextAttributes
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import javax.swing.JTable
import javax.swing.table.AbstractTableModel

internal enum class Column(val title: String, val width: Int, val type: Class<*>) {
    TIME("Time", 95, Long::class.javaObjectType),
    TYPE("Type", 80, String::class.java),
    METHOD("Method", 80, String::class.java),
    STATUS("Status", 80, Int::class.javaObjectType),
    HOST("Host", 170, String::class.java),
    PATH("Path / Operation", 380, String::class.java),
    DURATION("Duration", 80, Long::class.javaObjectType),
    SIZE("Size", 80, Long::class.javaObjectType),
}

internal class EntriesTableModel : AbstractTableModel() {
    var entries: List<NetworkEntry> = emptyList()
        private set

    fun setEntries(list: List<NetworkEntry>) {
        entries = list
        fireTableDataChanged()
    }

    fun entryAt(modelRow: Int): NetworkEntry? = entries.getOrNull(modelRow)

    override fun getRowCount() = entries.size
    override fun getColumnCount() = Column.entries.size
    override fun getColumnName(column: Int) = Column.entries[column].title
    override fun getColumnClass(columnIndex: Int): Class<*> = Column.entries[columnIndex].type

    override fun getValueAt(rowIndex: Int, columnIndex: Int): Any? {
        val e = entries.getOrNull(rowIndex) ?: return null
        return when (Column.entries[columnIndex]) {
            Column.TIME -> e.startTime
            Column.TYPE -> EntryText.typeLabel(e)
            Column.METHOD -> EntryText.methodLabel(e)
            Column.STATUS -> EntryText.statusSortKey(e)
            Column.HOST -> e.host
            Column.PATH -> EntryText.pathLabel(e)
            Column.DURATION -> EntryText.durationSortKey(e)
            Column.SIZE -> EntryText.sizeSortKey(e)
        }
    }
}

internal class EntryCellRenderer(private val model: EntriesTableModel) : ColoredTableCellRenderer() {
    override fun customizeCellRenderer(table: JTable, value: Any?, selected: Boolean, hasFocus: Boolean, row: Int, column: Int) {
        val e = model.entryAt(table.convertRowIndexToModel(row)) ?: return
        val col = Column.entries[table.convertColumnIndexToModel(column)]
        when (col) {
            Column.TIME -> append(EntryText.time(e.startTime), SimpleTextAttributes.GRAYED_ATTRIBUTES)
            Column.TYPE -> append(EntryText.typeLabel(e), Format.attrs(Format.typeColor(e)))
            Column.METHOD -> append(EntryText.methodLabel(e), Format.attrs(null, bold = true))
            Column.STATUS -> Format.statusColor(e).let { color -> append(EntryText.status(e), Format.attrs(color, bold = color != null)) }
            Column.HOST -> append(e.host)
            Column.PATH -> {
                val op = (e as? np.com.manjultamrakar.peephole.engine.model.HttpEntry)?.request?.graphql?.operationName
                if (op != null) {
                    append(op, Format.attrs(Format.GRAPHQL, bold = true))
                    append("  " + e.path, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                } else {
                    append(e.path)
                }
            }
            Column.DURATION -> append(EntryText.durationLabel(e))
            Column.SIZE -> append(EntryText.sizeLabel(e))
        }
    }
}
