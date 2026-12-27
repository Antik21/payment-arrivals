package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

/**
 * What a QR code or tag hands to the payer, together with the amount it asks for: after a part payment
 * that is only the missing part. A code cannot be described without saying how much.
 */
@Immutable
data class PaymentCodeUi(
    val uri: String,
    val asks: AmountUi,
) {
    init {
        require(uri.isNotBlank()) { "A payment code needs a URI" }
        require(asks.value.isNotBlank() && asks.symbol.isNotBlank()) { "A payment code needs its amount" }
    }
}
