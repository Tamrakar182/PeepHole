package np.com.manjultamrakar.peephole.ide.ui

import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import java.awt.Color

internal object Format {
    val SUCCESS = JBColor(Color(0x2E7D32), Color(0x6FBF73))
    val REDIRECT = JBColor(Color(0x1565C0), Color(0x64B5F6))
    val CLIENT_ERROR = JBColor(Color(0xE65100), Color(0xFFB74D))
    val SERVER_ERROR = JBColor(Color(0xC62828), Color(0xEF6C6C))
    val GRAPHQL = JBColor(Color(0xB0238A), Color(0xE57CC4))
    val WEBSOCKET = JBColor(Color(0x00796B), Color(0x4DB6AC))

    fun typeColor(e: NetworkEntry): Color? = when (e.kind) {
        EntryKind.GRAPHQL -> GRAPHQL
        EntryKind.WEBSOCKET -> WEBSOCKET
        EntryKind.REST -> null
    }

    fun statusColor(e: NetworkEntry): Color? = when (e) {
        is HttpEntry -> when {
            e.failure != null -> SERVER_ERROR
            e.response == null -> JBColor.GRAY
            else -> statusColor(e.response!!.code)
        }
        is WsEntry -> when {
            e.failure != null -> SERVER_ERROR
            e.closed != null || e.closing != null || e.open == null -> JBColor.GRAY
            else -> SUCCESS
        }
    }

    fun statusColor(code: Int): Color? = when (code) {
        in 200..299 -> SUCCESS
        in 300..399 -> REDIRECT
        in 400..499 -> CLIENT_ERROR
        in 500..599 -> SERVER_ERROR
        else -> null
    }

    fun attrs(color: Color?, bold: Boolean = false): SimpleTextAttributes = when {
        color == null && !bold -> SimpleTextAttributes.REGULAR_ATTRIBUTES
        else -> SimpleTextAttributes(if (bold) SimpleTextAttributes.STYLE_BOLD else SimpleTextAttributes.STYLE_PLAIN, color)
    }
}
