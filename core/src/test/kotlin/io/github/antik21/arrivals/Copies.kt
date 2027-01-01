package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.SentRefundQuery
import java.time.Instant

// The public models have no copy(); these keep the tests short.

internal fun PaymentOrder.copy(
    id: String = this.id,
    recipient: Address = this.recipient,
    token: Token = this.token,
    amount: TokenAmount = this.amount,
    reference: Address = this.reference,
    createdAt: Instant = this.createdAt,
    expiresAt: Instant = this.expiresAt,
    label: String? = this.label,
    message: String? = this.message,
    memo: String? = this.memo,
): PaymentOrder = PaymentOrder(id, recipient, token, amount, reference, createdAt, expiresAt, label, message, memo)

internal fun ObservedTransfer.copy(
    signature: Signature = this.signature,
    recipient: Address = this.recipient,
    asset: Asset = this.asset,
): ObservedTransfer =
    ObservedTransfer(
        signature,
        recipient,
        asset,
        amount,
        accountKeys,
        payer,
        slot,
        position,
        blockTime,
        confirmation,
        foundVia,
    )

internal fun SentRefundQuery.copy(
    sender: Address = this.sender,
    token: Token = this.token,
    destination: Address = this.destination,
    amount: TokenAmount = this.amount,
    memo: String = this.memo,
    notBefore: Instant = this.notBefore,
    earlierRefunds: Set<Signature> = this.earlierRefunds,
): SentRefundQuery = SentRefundQuery(sender, token, destination, amount, memo, notBefore, earlierRefunds)
