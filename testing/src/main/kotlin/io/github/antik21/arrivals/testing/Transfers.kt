package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private val made = AtomicInteger()

/** A valid signature that no other call in this process returns. */
public fun testSignature(): Signature {
    // Any 88 characters that start low enough decode to 64 bytes; the tail counts, without the digit zero.
    val number = made.incrementAndGet().toString().replace('0', 'z')
    return Signature("A$number".padStart(SIGNATURE_LENGTH, '5'))
}

private const val SIGNATURE_LENGTH = 88

/**
 * A transfer for tests of an application. By default it is the finalized payment of [order] in full, under its
 * reference, made when the order was.
 */
public fun observedTransfer(
    order: PaymentOrder,
    amount: TokenAmount = order.amount,
    signature: Signature = testSignature(),
    confirmation: Confirmation = Confirmation.Finalized,
    blockTime: Instant? = order.createdAt,
    asset: Asset = Asset.SplToken(order.token.mint, associated = true),
    recipient: Address = order.recipient,
    payer: Address? = null,
    accountKeys: Set<Address> = setOf(order.reference),
    foundVia: Set<Address> = accountKeys,
    slot: Long = 1,
    position: Int = 0,
): ObservedTransfer =
    ObservedTransfer(
        signature = signature,
        recipient = recipient,
        asset = asset,
        amount = amount,
        accountKeys = accountKeys,
        payer = payer,
        slot = slot,
        position = position,
        blockTime = blockTime,
        confirmation = confirmation,
        foundVia = foundVia,
    )
