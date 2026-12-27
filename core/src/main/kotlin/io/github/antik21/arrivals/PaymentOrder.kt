package io.github.antik21.arrivals

import java.time.Instant

/**
 * What the receiver expects to be paid. Persist it before showing the request to the payer.
 *
 * [reference] must be unique per order and come from a CSPRNG (see [OrderFactory]).
 * Throws [IllegalArgumentException] for a blank [id], a zero [amount], decimals that differ from [token],
 * or [expiresAt] not after [createdAt]. [label], [message] and [memo] are shown by wallets; [memo] is public on chain.
 */
public data class PaymentOrder(
    val id: String,
    val recipient: Address,
    val token: Token,
    val amount: TokenAmount,
    val reference: Address,
    val createdAt: Instant,
    val expiresAt: Instant,
    val label: String? = null,
    val message: String? = null,
    val memo: String? = null,
) {
    init {
        require(id.isNotBlank()) { "Order id is blank" }
        require(amount.baseUnits > 0u) { "Order amount is zero" }
        require(amount.decimals == token.decimals) { "Amount and token decimals differ" }
        require(expiresAt > createdAt) { "Order expires before it is created" }
    }
}
