package np.com.manjultamrakar.peephole.platform

internal fun String.codePointLength(): Int {
    var n = 0
    var i = 0
    while (i < length) {
        i += unitsAt(i)
        n++
    }
    return n
}

internal fun String.takeCodePoints(n: Int): String {
    var i = 0
    var left = n
    while (i < length && left-- > 0) i += unitsAt(i)
    return substring(0, i)
}

private fun String.unitsAt(i: Int) = if (this[i].isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) 2 else 1

internal fun urlDecode(s: String): String {
    if ('%' !in s) return s.replace('+', ' ')
    val sb = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        if (s[i] != '%') {
            sb.append(if (s[i] == '+') ' ' else s[i])
            i++
            continue
        }
        val bytes = ArrayList<Byte>()
        while (i < s.length && s[i] == '%') {
            val high = s.getOrNull(i + 1)?.digitToIntOrNull(16)
            val low = s.getOrNull(i + 2)?.digitToIntOrNull(16)
            require(high != null && low != null) { "Malformed escape" }
            bytes += (high * 16 + low).toByte()
            i += 3
        }
        sb.append(bytes.toByteArray().decodeToString())
    }
    return sb.toString()
}
