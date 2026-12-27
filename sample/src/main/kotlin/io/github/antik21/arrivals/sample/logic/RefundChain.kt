package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.rpc.TransactionOutcome

/** The node, as refunds need it. */
interface RefundChain {
    /** @throws java.io.IOException when the node cannot be relied on. */
    suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destination: Address?,
    ): RefundTransaction

    /** Sending the same bytes again cannot pay twice. */
    suspend fun send(signed: ByteArray)
}

/** What became of a refund. Both rules belong to `:core`. */
interface RefundRecovery {
    /** @throws java.io.IOException when the node cannot be asked. */
    suspend fun outcome(
        signature: String,
        lastValidBlockHeight: Long,
    ): TransactionOutcome

    /**
     * A refund found by its memo on the sending account. Seeing nothing proves nothing.
     *
     * @throws java.io.IOException when the node cannot be asked.
     */
    suspend fun find(
        query: SentRefundQuery,
        resumeBefore: String?,
    ): RefundSearch
}
