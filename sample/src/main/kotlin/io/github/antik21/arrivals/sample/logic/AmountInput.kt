package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.TokenAmount

enum class AmountProblem { NotANumber, Separators, Ambiguous, Zero, TooManyDecimals, TooLarge }

sealed interface AmountInput {
    /** Nothing to judge yet: the create button stays off without a complaint. */
    data object Incomplete : AmountInput

    data class Valid(
        val amount: TokenAmount,
    ) : AmountInput

    data class Invalid(
        val problem: AmountProblem,
    ) : AmountInput
}

private const val GROUP = 3
private val DIGITS = Regex("[0-9]*")

/**
 * Reads typed text with a point or a comma. Text that could mean a thousand or one, such as `1,000`,
 * is refused instead of guessed.
 */
fun readAmount(
    text: String,
    decimals: Int,
): AmountInput {
    val parts = text.trim().split('.', ',')
    if (parts.size > 2) return AmountInput.Invalid(AmountProblem.Separators)
    if (!parts.all(DIGITS::matches)) return AmountInput.Invalid(AmountProblem.NotANumber)
    val whole = parts[0]
    val fraction = parts.getOrNull(1)
    return when {
        whole.isEmpty() && fraction.isNullOrEmpty() -> {
            if (fraction == null) AmountInput.Incomplete else AmountInput.Invalid(AmountProblem.NotANumber)
        }

        whole.isEmpty() -> {
            AmountInput.Invalid(AmountProblem.NotANumber)
        }

        fraction == null -> {
            judge(whole, "", decimals)
        }

        fraction.isEmpty() -> {
            AmountInput.Incomplete
        }

        fraction.length == GROUP && whole != "0" && whole.length <= GROUP -> {
            AmountInput.Invalid(AmountProblem.Ambiguous)
        }

        else -> {
            judge(whole, fraction, decimals)
        }
    }
}

private fun judge(
    whole: String,
    fraction: String,
    decimals: Int,
): AmountInput {
    if (fraction.length > decimals) return AmountInput.Invalid(AmountProblem.TooManyDecimals)
    val units =
        (whole + fraction.padEnd(decimals, '0')).toULongOrNull()
            ?: return AmountInput.Invalid(AmountProblem.TooLarge)
    if (units > 0u) return AmountInput.Valid(TokenAmount(units, decimals))
    // "0" may be the start of "0.5".
    val started = fraction.length < decimals && whole == "0"
    return if (started) AmountInput.Incomplete else AmountInput.Invalid(AmountProblem.Zero)
}
