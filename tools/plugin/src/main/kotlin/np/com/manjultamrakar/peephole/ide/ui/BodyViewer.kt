package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.fileTypes.UnknownFileType
import com.intellij.openapi.project.Project
import com.intellij.ui.EditorTextField
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import np.com.manjultamrakar.peephole.ide.settings.InspectorSettings
import np.com.manjultamrakar.peephole.engine.format.BodyText
import np.com.manjultamrakar.peephole.engine.format.Fold
import np.com.manjultamrakar.peephole.protocol.Body
import java.awt.BorderLayout
import java.awt.datatransfer.StringSelection
import javax.swing.JPanel

internal class BodyViewer(
    private val project: Project,
    extraActions: List<com.intellij.openapi.actionSystem.AnAction> = emptyList(),
    contentName: String = "Body",
) : JPanel(BorderLayout()) {
    private val info = JBLabel().apply {
        foreground = JBUI.CurrentTheme.ContextHelp.FOREGROUND
        border = JBUI.Borders.empty(3, 6)
    }
    private val editor = EditorTextField(EditorFactory.getInstance().createDocument(""), project, PlainTextFileType.INSTANCE, true, false).apply {
        addSettingsProvider { e ->
            e.setHorizontalScrollbarVisible(true)
            e.setVerticalScrollbarVisible(true)
            e.settings.isLineNumbersShown = true
            e.settings.isFoldingOutlineShown = true
            e.settings.isUseSoftWraps = true
            e.settings.additionalLinesCount = 0
            e.setBorder(JBUI.Borders.empty())
            e.foldingModel.isFoldingEnabled = true
            applyFolds(e)
        }
    }

    private var shownText = ""
    private var folds: List<Fold> = emptyList()

    init {
        val actions = DefaultActionGroup(
            object : DumbAwareAction("Expand All", "Expand all blocks", AllIcons.Actions.Expandall) {
                override fun actionPerformed(e: AnActionEvent) = setExpanded(true)
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = folds.isNotEmpty() }
                override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
            },
            object : DumbAwareAction("Collapse All", "Collapse all nested blocks", AllIcons.Actions.Collapseall) {
                override fun actionPerformed(e: AnActionEvent) = setExpanded(false)
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = folds.isNotEmpty() }
                override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
            },
            object : DumbAwareAction("Copy $contentName", "Copy the ${contentName.lowercase()} as shown", AllIcons.Actions.Copy) {
                override fun actionPerformed(e: AnActionEvent) = CopyPasteManager.getInstance().setContents(StringSelection(shownText))
                override fun update(e: AnActionEvent) { e.presentation.isEnabled = shownText.isNotEmpty() }
                override fun getActionUpdateThread() = com.intellij.openapi.actionSystem.ActionUpdateThread.EDT
            },
        )
        if (extraActions.isNotEmpty()) {
            actions.addSeparator()
            extraActions.forEach { actions.add(it) }
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("PeepholeBody", actions, true).apply {
            targetComponent = this@BodyViewer
            component.isOpaque = false
            component.border = JBUI.Borders.empty()
        }
        val header = JPanel(BorderLayout()).apply {
            add(info, BorderLayout.CENTER)
            add(toolbar.component, BorderLayout.EAST)
        }
        add(header, BorderLayout.NORTH)
        add(editor, BorderLayout.CENTER)
    }

    fun showBody(body: Body?, emptyText: String = "No body") {
        val shown = BodyText.describe(body, emptyText)
        show(shown.text, shown.meta, shown.contentType)
    }

    fun show(text: String, meta: String?, contentType: String?, extension: String? = null, verbatim: Boolean = false) {
        val formatted = BodyText.format(text, contentType, extension, InspectorSettings.getInstance().state.prettyPrintJson, verbatim)
        val ext = formatted.extension
        info.text = listOfNotNull(meta?.takeIf { it.isNotEmpty() }, formatted.note).joinToString(" · ")
        shownText = formatted.text
        folds = formatted.folds()
        val document = EditorFactory.getInstance().createDocument(shownText)
        editor.setNewDocumentAndFileType(fileType(ext), document)
        editor.setCaretPosition(0)
        editor.editor?.let { applyFolds(it) }
    }

    private fun applyFolds(e: Editor) {
        if (folds.isEmpty() || e.document.textLength != shownText.length) return
        val model = e.foldingModel
        model.runBatchFoldingOperation {
            for ((start, end, placeholder) in folds) {
                if (model.getFoldRegion(start, end) == null) model.addFoldRegion(start, end, placeholder)
            }
        }
    }

    private fun setExpanded(expanded: Boolean) {
        val e = editor.editor as? EditorEx ?: return
        applyFolds(e)
        val regions = e.foldingModel.allFoldRegions
        e.foldingModel.runBatchFoldingOperation {
            for (r in regions) {
                val outermost = regions.none { o -> o !== r && o.startOffset <= r.startOffset && o.endOffset >= r.endOffset }
                r.isExpanded = expanded || outermost
            }
        }
    }

    private fun fileType(extension: String?): FileType {
        if (extension == null) return PlainTextFileType.INSTANCE
        val ft = FileTypeManager.getInstance().getFileTypeByExtension(extension)
        return if (ft is UnknownFileType) PlainTextFileType.INSTANCE else ft
    }
}
