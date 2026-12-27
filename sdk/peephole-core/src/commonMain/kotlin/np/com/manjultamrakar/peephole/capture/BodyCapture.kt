package np.com.manjultamrakar.peephole.capture

import np.com.manjultamrakar.peephole.Peephole
import np.com.manjultamrakar.peephole.platform.decodeText
import np.com.manjultamrakar.peephole.platform.gunzip
import np.com.manjultamrakar.peephole.protocol.Base64Codec
import np.com.manjultamrakar.peephole.protocol.Body
import np.com.manjultamrakar.peephole.protocol.Header
import kotlin.jvm.JvmStatic

/** Used by the client integrations. Not for direct use. */
object BodyCapture {

    const val REDACTED = "██"

    @JvmStatic
    fun fromBytes(bytes: ByteArray, contentType: String?, totalSize: Long, maxBytes: Long, contentEncoding: String? = null): Body {
        var data = bytes
        var size = totalSize
        var truncated = (totalSize >= 0 && totalSize > bytes.size) || (totalSize < 0 && bytes.size >= maxBytes)
        if (contentEncoding != null && contentEncoding.trim().equals("gzip", ignoreCase = true)) {
            gunzip(bytes, maxBytes)?.let { (unzipped, complete) ->
                data = unzipped
                if (!truncated && complete) size = unzipped.size.toLong()
                truncated = truncated || !complete
            }
        }
        if (data.size > maxBytes) {
            data = data.copyOf(maxBytes.toInt())
            truncated = true
        }
        if (size < 0 && !truncated) size = data.size.toLong()
        val text = textOf(data, contentType, truncated)
        return if (text != null) {
            Body(text = text, contentType = contentType, size = size, truncated = truncated)
        } else {
            Body(base64 = Base64Codec.encode(data), contentType = contentType, size = size, truncated = truncated)
        }
    }

    @JvmStatic
    fun omitted(reason: String, contentType: String?, size: Long): Body =
        Body(contentType = contentType, size = size, omittedReason = reason)

    @JvmStatic
    fun headers(pairs: Iterable<Pair<String, String>>): List<Header> {
        val redact = Peephole.config.redactHeaders
        return pairs.map { (name, value) ->
            val shouldRedact = redact.any { it.equals(name, ignoreCase = true) }
            Header(name, if (shouldRedact) REDACTED else value)
        }
    }

    private fun charsetOf(contentType: String?): String? =
        contentType?.let { CHARSET.find(it) }?.groupValues?.get(1)?.trim('"', '\'')

    @JvmStatic
    fun isTextContentType(contentType: String?): Boolean? {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        if (ct.startsWith("text/")) return true
        if (TEXT_HINTS.any { ct.contains(it) }) return true
        if (ct.startsWith("image/") || ct.startsWith("audio/") || ct.startsWith("video/") || ct.startsWith("font/")) return false
        if (ct == "application/octet-stream" || ct.contains("protobuf") || ct.contains("grpc") || ct == "application/zip" || ct == "application/pdf") return false
        return null
    }

    private fun textOf(data: ByteArray, contentType: String?, truncated: Boolean): String? {
        if (data.isEmpty()) return ""
        val hint = isTextContentType(contentType)
        if (hint == false) return null
        val charset = charsetOf(contentType)
        val text = decodeText(data, charset, strict = true)
            ?: (if (hint == true || truncated) decodeText(data, charset, strict = false) else null)
            ?: return null
        if (hint == true) return text
        val controls = text.count { it < ' ' && it != '\n' && it != '\r' && it != '\t' }
        return if (controls == 0) text else null
    }

    private val CHARSET = Regex("charset\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE)
    private val TEXT_HINTS = listOf("json", "xml", "graphql", "javascript", "x-www-form-urlencoded", "html", "yaml", "csv", "event-stream")
}
