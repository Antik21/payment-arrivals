package io.github.antik21.arrivals

import java.time.Instant

/**
 * What the receiver expects to be paid. Persist it before showing the request to the payer.
 *
 * [reference] must be unique per order and come from a CSPRNG (see [OrderFactory]).
 * Throws [IllegalArgumentException] for a blank [id], a zero [amount], decimals that differ from [token],
 * or [expiresAt] not after [createdAt]. [label], [message] and [memo] are shown by wallets; [memo] is public on chain.
 */
public class PaymentOrder(
    public val id: String,
    public val recipient: Address,
    public val token: Token,
    public val amount: TokenAmount,
    public val reference: Address,
    public val createdAt: Instant,
    public val expiresAt: Instant,
    public val label: String? = null,
    public val message: String? = null,
    public val memo: String? = null,
) {
    init {
        require(id.isNotBlank()) { "Order id is blank" }
        require(amount.baseUnits > 0u) { "Order amount is zero" }
        require(amount.decimals == token.decimals) { "Amount and token decimals differ" }
        require(expiresAt > createdAt) { "Order expires before it is created" }
    }

    override fun equals(other: Any?): Boolean =
        other is PaymentOrder &&
            id == other.id &&
            recipient == other.recipient &&
            token == other.token &&
            amount == other.amount &&
            reference == other.reference &&
            createdAt == other.createdAt &&
            expiresAt == other.expiresAt &&
            label == other.label &&
            message == other.message &&
            memo == other.memo

    override fun hashCode(): Int =
        listOf(id, recipient, token, amount, reference, createdAt, expiresAt, label, message, memo).hashCode()

    // The texts may name a customer or a purchase, and this ends up in logs.
    override fun toString(): String =
        "PaymentOrder(id=$id, recipient=$recipient, token=$token, amount=${amount.toDecimalString()}, " +
            "reference=$reference, createdAt=$createdAt, expiresAt=$expiresAt)"
}
