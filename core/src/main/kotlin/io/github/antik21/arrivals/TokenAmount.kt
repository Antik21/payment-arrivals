package io.github.antik21.arrivals

/**
 * An exact amount: [baseUnits] is the on-chain integer, [decimals] places it in user units.
 *
 * No floating point is involved anywhere. Throws [IllegalArgumentException] when [decimals] is outside 0..255.
 */
public data class TokenAmount(
    val baseUnits: ULong,
    val decimals: Int,
) {
    init {
        require(decimals in 0..MAX_DECIMALS) { "Decimals out of range: $decimals" }
    }

    /** User units without exponent or trailing zeros, with a leading `0` below one. */
    public fun toDecimalString(): String {
        val digits = baseUnits.toString().padStart(decimals + 1, '0')
        val whole = digits.dropLast(decimals)
        val fraction = digits.takeLast(decimals).trimEnd('0')
        return if (fraction.isEmpty()) whole else "$whole.$fraction"
    }

    public companion object {
        internal const val MAX_DECIMALS = 255
        internal val DECIMAL_TEXT = Regex("([0-9]+)(?:\\.([0-9]+))?")

        /**
         * Parses user units such as `"1.5"`. Surrounding spaces, signs, exponents and `.5` are refused.
         *
         * @throws IllegalArgumentException on bad text, more than [decimals] fraction digits or a u64 overflow.
         */
        public fun parse(
            text: String,
            decimals: Int,
        ): TokenAmount {
            val match = requireNotNull(DECIMAL_TEXT.matchEntire(text)) { "Not a decimal amount: $text" }
            val (whole, fraction) = match.destructured
            require(fraction.length <= decimals) { "More than $decimals decimal places: $text" }
            val units = (whole + fraction.padEnd(decimals, '0')).toULongOrNull()
            return TokenAmount(requireNotNull(units) { "Amount does not fit in u64: $text" }, decimals)
        }
    }
}
