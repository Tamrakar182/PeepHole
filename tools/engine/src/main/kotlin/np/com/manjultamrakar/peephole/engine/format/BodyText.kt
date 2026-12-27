package np.com.manjultamrakar.peephole.engine.format

import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.Json

data class Fold(val start: Int, val end: Int, val placeholder: String)

object BodyText {
    data class Description(val text: String, val meta: String?, val contentType: String?)

    class Formatted(
        val text: String,
        val extension: String?,
        val note: String?,
    ) {
        fun folds(): List<Fold> = if (extension == "json" || extension == "graphql") foldRanges(text, extension == "graphql") else emptyList()
    }

    fun describe(body: Body?, emptyText: String = "No body"): Description {
        if (body == null) {
            return Description(emptyText, null, null)
        }
        val meta = listOfNotNull(
            body.contentType,
            if (body.size >= 0) EntryText.size(body.size) else null,
            if (body.truncated) "truncated" else null,
        ).joinToString(" · ")
        return when {
            body.omittedReason != null -> Description(body.omittedReason!!, meta, null)
            body.text != null -> Description(if (body.text!!.isEmpty()) "(empty)" else body.text!!, meta, body.contentType)
            body.base64 != null -> Description(hexDump(Base64Codec.decode(body.base64!!)), "$meta · binary (hex)", null)
            else -> Description(emptyText, meta, null)
        }
    }

    fun format(text: String, contentType: String?, extension: String? = null, pretty: Boolean = true, verbatim: Boolean = false): Formatted {
        var source = text
        var ext = extension ?: extensionFor(contentType, text)
        var note: String? = null
        if (extension == null) {
            recordSeparated(text)?.let { records ->
                ext = "json"
                if (records.size == 1) {
                    source = records[0]
                } else {
                    source = records.joinToString(",", "[", "]")
                    note = "${records.size} records (␞-separated), shown as an array"
                }
            }
        }
        val shown = when (ext) {
            "json" -> when {
                !pretty -> source
                verbatim -> Json.reformatOrNull(source) ?: source
                else -> Json.prettyOrNull(source) ?: source
            }
            "graphql" -> GraphQLFormatter.formatOrNull(source) ?: source
            else -> source
        }
        return Formatted(shown.replace("\r\n", "\n").replace('\r', '\n'), ext, note)
    }

    private fun recordSeparated(text: String): List<String>? {
        if ('\u001E' !in text) return null
        val records = text.split('\u001E').map { it.trim() }.filter { it.isNotEmpty() }
        if (records.isEmpty() || records.any { Json.parseOrNull(it) == null }) return null
        return records
    }

    private fun foldRanges(text: String, graphql: Boolean): List<Fold> {
        if (text.length > 4_000_000) return emptyList()
        val out = ArrayList<Fold>()
        val stack = ArrayDeque<Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                graphql && c == '#' -> i = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                graphql && text.startsWith("\"\"\"", i) -> i = text.indexOf("\"\"\"", i + 3).let { if (it < 0) text.length else it + 2 }
                c == '"' -> {
                    i++
                    while (i < text.length && text[i] != '"' && text[i] != '\n') i += if (text[i] == '\\') 2 else 1
                }
                c == '{' || c == '[' -> stack.addLast(i)
                c == '}' || c == ']' -> {
                    val open = stack.removeLastOrNull()
                    if (open != null && (text[open] == '{') == (c == '}') && text.indexOf('\n', open) in open until i) {
                        out += Fold(open, i + 1, if (c == '}') "{…}" else "[…]")
                        if (out.size >= 20_000) return out
                    }
                }
            }
            i++
        }
        return out
    }

    private fun extensionFor(contentType: String?, text: String): String? {
        val ct = contentType?.lowercase() ?: ""
        val trimmed = text.trimStart()
        return when {
            ct.contains("json") -> "json"
            ct.contains("graphql") -> "graphql"
            ct.contains("html") -> "html"
            ct.contains("xml") -> "xml"
            ct.contains("javascript") -> "js"
            ct.contains("css") -> "css"
            (trimmed.startsWith("{") || trimmed.startsWith("[")) && Json.parseOrNull(text.trim()) != null -> "json"
            trimmed.startsWith("<?xml") -> "xml"
            else -> null
        }
    }

    fun hexDump(bytes: ByteArray, limit: Int = 16 * 1024): String {
        val sb = StringBuilder()
        val n = minOf(bytes.size, limit)
        var i = 0
        while (i < n) {
            sb.append(String.format("%08x  ", i))
            val end = minOf(i + 16, n)
            for (j in i until i + 16) {
                if (j < end) sb.append(String.format("%02x ", bytes[j])) else sb.append("   ")
                if (j == i + 7) sb.append(' ')
            }
            sb.append(" |")
            for (j in i until end) {
                val c = bytes[j].toInt() and 0xff
                sb.append(if (c in 32..126) c.toChar() else '.')
            }
            sb.append("|\n")
            i += 16
        }
        if (bytes.size > n) sb.append("… ${bytes.size - n} more bytes\n")
        return sb.toString()
    }
}
