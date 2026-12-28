package io.github.antik21.arrivals.sample.format

private const val GROUP = 4

/** The one way an amount is written: with a decimal point, also when a locale's keyboard types a comma. */
fun decimalText(raw: String): String = raw.replace(',', '.')

/** An address in groups over two lines, to be compared by eye. For display only: spaces are not part of it. */
fun groupedKey(key: String): String {
    val groups = key.chunked(GROUP)
    if (groups.isEmpty()) return ""
    return groups.chunked((groups.size + 1) / 2).joinToString("\n") { it.joinToString(" ") }
}

/** "2.50 USDC" that a line break cannot take apart. */
fun unbroken(amount: String): String = amount.replaceFirst(' ', '\u00A0')
