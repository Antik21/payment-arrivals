package io.github.antik21.arrivals.refund

/** Why no refund transaction was built. */
public sealed class RefundException(
    message: String,
) : Exception(message) {
    /** No safe destination can be derived from the chain, or the given one is unsafe: ask the payer for a wallet. */
    public class AddressRequired(
        message: String,
    ) : RefundException(message)

    /** This transfer or amount must not be refunded by the builder. */
    public class NotRefundable(
        message: String,
    ) : RefundException(message)
}
