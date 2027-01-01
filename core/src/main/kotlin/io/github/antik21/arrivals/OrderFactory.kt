package io.github.antik21.arrivals

import java.time.Clock
import java.time.Duration

/** Creates orders with a fresh 32-byte reference and timestamps from the injected sources. */
public class OrderFactory(
    private val clock: Clock = Clock.systemUTC(),
    private val random: RandomSource = SecureRandomSource(),
) {
    /**
     * A new order valid for [validFor] from now.
     *
     * [amount] is in user units of [token], parsed by [TokenAmount.parse].
     * The caller keeps [id] unique and persists the result.
     *
     * @throws IllegalArgumentException when the amount or another order field is invalid.
     */
    public fun create(
        id: String,
        recipient: Address,
        token: Token,
        amount: String,
        validFor: Duration,
        label: String? = null,
        message: String? = null,
        memo: String? = null,
    ): PaymentOrder {
        val createdAt = clock.instant()
        return PaymentOrder(
            id = id,
            recipient = recipient,
            token = token,
            amount = TokenAmount.parse(amount, token.decimals),
            reference = Address.of(random.bytes(Address.SIZE)),
            createdAt = createdAt,
            expiresAt = createdAt + validFor,
            label = label,
            message = message,
            memo = memo,
        )
    }
}
