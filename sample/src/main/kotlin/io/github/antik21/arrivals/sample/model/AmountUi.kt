package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

/** A formatted figure and its token symbol, apart so that a long symbol never squeezes the figure. */
@Immutable
data class AmountUi(
    val value: String,
    val symbol: String,
) {
    val text: String get() = "$value $symbol"
}
