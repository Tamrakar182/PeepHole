package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.ui.SimpleListCellRenderer
import javax.swing.JList

class TextListCellRenderer<T : Any>(private val emptyText: String, private val textOf: (T) -> String) : SimpleListCellRenderer<T>() {
    override fun customize(list: JList<out T>, value: T?, index: Int, selected: Boolean, hasFocus: Boolean) {
        text = value?.let(textOf) ?: emptyText
    }
}
