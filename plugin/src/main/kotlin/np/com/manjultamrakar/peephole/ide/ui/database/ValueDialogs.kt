package np.com.manjultamrakar.peephole.ide.ui.database

import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.fileTypes.UnknownFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.EditorTextField
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue
import np.com.manjultamrakar.peephole.protocol.Json
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

internal fun textEditor(project: Project, text: String, extension: String?): EditorTextField {
    val type = extension?.let { FileTypeManager.getInstance().getFileTypeByExtension(it) }?.takeIf { it !is UnknownFileType } ?: PlainTextFileType.INSTANCE
    val document = EditorFactory.getInstance().createDocument(StringUtil.convertLineSeparators(text))
    return EditorTextField(document, project, type, false, false).apply {
        addSettingsProvider { e ->
            e.setHorizontalScrollbarVisible(true)
            e.setVerticalScrollbarVisible(true)
            e.settings.isLineNumbersShown = true
            e.settings.isUseSoftWraps = true
            e.settings.additionalLinesCount = 0
        }
    }
}

/** Edits one value of any size. JSON opens formatted and is saved the way it was stored. */
internal class EditValueDialog(project: Project, private val column: DbColumn, private val original: DbValue) : DialogWrapper(project) {
    private val originalText = if (original == DbValue.Null) "" else DbText.plain(original)
    private val isJson = DbText.isJson(original)
    private val initialText = StringUtil.convertLineSeparators(if (isJson) Json.reformatOrNull(originalText)!! else originalText)
    private val editor = textEditor(project, initialText, if (isJson) "json" else null)
    private val nullBox = JBCheckBox("NULL", original == DbValue.Null)
    private val compactBox = JBCheckBox("Save JSON compact", isJson && '\n' !in originalText.trim())

    var value: DbValue = original
        private set

    init {
        title = "Edit ${column.name}"
        editor.isEnabled = !nullBox.isSelected
        nullBox.isEnabled = !column.notNull
        nullBox.addActionListener { editor.isEnabled = !nullBox.isSelected }
        init()
    }

    override fun getDimensionServiceKey() = "Peephole.EditValue"
    override fun getPreferredFocusedComponent(): JComponent = if (nullBox.isSelected) nullBox else editor

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(6))).apply {
        preferredSize = JBUI.size(640, 420)
        add(JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            val constraint = if (column.notNull) " NOT NULL" else ""
            add(JBLabel("${column.type.ifEmpty { "(no type)" }}$constraint" + if (original is DbValue.Blob) " · hexadecimal bytes" else ""))
            add(nullBox)
            if (original !is DbValue.Blob) {
                add(JButton("Format JSON").apply { addActionListener { reformat(true) } })
                add(compactBox)
            }
        }, BorderLayout.NORTH)
        add(editor, BorderLayout.CENTER)
    }

    private fun reformat(pretty: Boolean) {
        Json.reformatOrNull(editor.text, pretty)?.let { editor.text = it }
    }

    private fun parse(): DbValue {
        if (nullBox.isSelected) return DbValue.Null
        val text = editor.text
        // Untouched text must not come back with other line breaks or indentation.
        if (text == initialText && original != DbValue.Null && (!isJson || compactBox.isSelected == ('\n' !in originalText.trim()))) return original
        val stored = if (compactBox.isSelected) Json.reformatOrNull(text, pretty = false) ?: text else text
        return DbText.parse(stored, column, original)
    }

    override fun doValidate(): ValidationInfo? {
        try {
            parse()
        } catch (e: IllegalArgumentException) {
            return ValidationInfo(e.message ?: "Invalid value", editor)
        }
        if (isJson && !nullBox.isSelected && Json.parseOrNull(editor.text.trim()) == null) {
            return ValidationInfo("This is no longer valid JSON", editor).asWarning().withOKEnabled()
        }
        return null
    }

    override fun doOKAction() {
        value = try {
            parse()
        } catch (_: IllegalArgumentException) {
            return
        }
        super.doOKAction()
    }
}

/** Collects the values of a new row. */
internal class InsertRowDialog(project: Project, private val table: DbTable) : DialogWrapper(project) {
    private enum class Mode(private val label: String) {
        VALUE("Value"), NULL("NULL"), DEFAULT("Default");
        override fun toString() = label
    }

    private inner class Field(val column: DbColumn) {
        // `INTEGER PRIMARY KEY` is numbered by SQLite when left out.
        val isAutoNumbered = column.primaryKey > 0 && column.type.equals("INTEGER", true) && table.columns.count { it.primaryKey > 0 } == 1
        val text = JBTextField(30)
        val mode = ComboBox(buildList {
            add(Mode.VALUE)
            if (!column.notNull && !isAutoNumbered) add(Mode.NULL)
            if (column.defaultValue != null || isAutoNumbered) add(Mode.DEFAULT)
        }.toTypedArray()).apply { prototypeDisplayValue = Mode.DEFAULT }
        val panel = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            add(text, BorderLayout.CENTER)
            add(mode, BorderLayout.EAST)
        }

        init {
            mode.selectedItem = when {
                column.defaultValue != null || isAutoNumbered -> Mode.DEFAULT
                column.notNull -> Mode.VALUE
                else -> Mode.NULL
            }
            text.emptyText.text = column.defaultValue ?: if (isAutoNumbered) "generated" else column.type
            // Typing implies that a value is wanted.
            text.document.addDocumentListener(object : com.intellij.ui.DocumentAdapter() {
                override fun textChanged(e: javax.swing.event.DocumentEvent) {
                    if (text.text.isNotEmpty()) mode.selectedItem = Mode.VALUE
                }
            })
        }

        fun value(): DbValue? = when (mode.selectedItem as Mode) {
            Mode.VALUE -> DbText.parse(text.text, column)
            Mode.NULL -> DbValue.Null
            Mode.DEFAULT -> null
        }
    }

    private val fields = table.columns.filter { !it.generated }.map { Field(it) }

    var values: Map<String, DbValue> = emptyMap()
        private set

    init {
        title = "Add Row to ${table.name}"
        setOKButtonText("Add")
        init()
    }

    override fun getPreferredFocusedComponent(): JComponent? = (fields.firstOrNull { !it.isAutoNumbered } ?: fields.firstOrNull())?.text

    override fun createCenterPanel(): JComponent {
        val form = FormBuilder.createFormBuilder()
        fields.forEach { f ->
            form.addLabeledComponent("${f.column.name}  ${f.column.type}${if (f.column.notNull) " *" else ""}:", f.panel)
        }
        val content = JPanel(BorderLayout()).apply { add(form.panel, BorderLayout.NORTH) }
        return ScrollPaneFactory.createScrollPane(content, true).apply {
            preferredSize = JBUI.size(560, (fields.size * 36 + 24).coerceIn(80, 480))
        }
    }

    override fun doValidate(): ValidationInfo? {
        for (f in fields) {
            try {
                f.value()
            } catch (e: IllegalArgumentException) {
                return ValidationInfo(e.message ?: "Invalid value", f.text)
            }
        }
        return null
    }

    override fun doOKAction() {
        values = try {
            fields.mapNotNull { f -> f.value()?.let { f.column.name to it } }.toMap()
        } catch (_: IllegalArgumentException) {
            return
        }
        super.doOKAction()
    }
}
