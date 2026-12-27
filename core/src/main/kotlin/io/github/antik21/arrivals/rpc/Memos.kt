package io.github.antik21.arrivals.rpc

/**
 * The memos of the `memo` field of `getSignaturesForAddress`: `[<UTF-8 bytes>] <text>`, joined by `; `.
 * The text may contain that separator itself, so only the length says where it ends. Null when it does not add up.
 */
internal fun parseMemos(field: String): List<String>? {
    val bytes = field.encodeToByteArray()
    val memos = mutableListOf<String>()
    var at = 0
    while (true) {
        val prefix = LENGTH.matchAt(String(bytes, at, minOf(bytes.size - at, PREFIX_BYTES), Charsets.ISO_8859_1), 0)
        val length = prefix?.groupValues?.get(1)?.toInt() ?: return null
        val start = at + prefix.value.length
        if (length > bytes.size - start) return null
        val end = start + length
        memos += bytes.decodeToString(start, end)
        if (end == bytes.size) return memos
        if (bytes.size < end + 2 || bytes[end] != ';'.code.toByte() || bytes[end + 1] != ' '.code.toByte()) return null
        at = end + 2
    }
}

private val LENGTH = Regex("""\[(0|[1-9][0-9]{0,5})] """)
private const val PREFIX_BYTES = 9
