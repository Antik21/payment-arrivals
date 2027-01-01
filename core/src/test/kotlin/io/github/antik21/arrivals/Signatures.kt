package io.github.antik21.arrivals

// Tests name their transactions; on the wire and in the library a name is a valid signature that spells it.
private const val LENGTH = 87
private const val END = "Zx"
private val ESCAPES = mapOf('0' to 'a', '-' to 'b', 'O' to 'c', 'I' to 'd', 'l' to 'e', 'Z' to 'z', ' ' to 'f')
private val BACK = ESCAPES.entries.associate { it.value to it.key }

internal val ENCODED = Regex("S[1-9A-HJ-NP-Za-km-z]{86}")

internal fun sig(name: String): Signature {
    val spelled = name.map { ESCAPES[it]?.let { code -> "Z$code" } ?: "$it" }.joinToString("")
    return Signature("S$spelled$END".padEnd(LENGTH, 'z'))
}

internal fun nameOf(text: String): String {
    if (!text.startsWith("S") || !text.trimEnd('z').endsWith(END)) return text
    val spelled = text.drop(1).substringBefore(END)
    return Regex("Z(.)").replace(spelled) { BACK.getValue(it.groupValues[1].single()).toString() }
}

internal val Signature.name: String get() = nameOf(base58)
