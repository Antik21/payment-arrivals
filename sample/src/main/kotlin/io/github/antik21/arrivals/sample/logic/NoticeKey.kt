package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.ObservedTransfer

/** What one notice is about: a transaction can deliver two assets to one wallet. The stored rows are keyed alike. */
data class NoticeKey(
    val signature: Signature,
    val recipient: Address,
    val asset: Asset,
)

val ObservedTransfer.noticeKey: NoticeKey get() = NoticeKey(signature, recipient, asset)

/**
 * Where refunds of this transfer are recorded; null for one that cannot have any. A record names no asset because
 * only the order's token is refunded, so of two assets of one transaction it is the paying one's.
 */
fun ObservedTransfer.refundKey(order: PaymentOrder): TransferKey? =
    if (pays(order)) TransferKey(signature.base58, recipient) else null
