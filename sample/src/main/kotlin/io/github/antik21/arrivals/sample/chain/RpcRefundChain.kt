package io.github.antik21.arrivals.sample.chain

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundFinder
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.sample.logic.RefundChain
import io.github.antik21.arrivals.sample.logic.RefundRecovery

class RpcRefundChain(
    private val rpc: RpcClient,
) : RefundChain,
    RefundRecovery {
    private val builder = RefundBuilder(rpc)
    private val finder = RefundFinder(rpc)

    override suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destination: Address?,
    ) = builder.build(order, transfer, amount, AlreadyRefunded(alreadyRefunded), destination)

    override suspend fun send(signed: ByteArray) {
        rpc.sendTransaction(signed)
    }

    override suspend fun outcome(
        signature: String,
        lastValidBlockHeight: Long,
    ) = rpc.transactionOutcome(Signature(signature), lastValidBlockHeight)

    override suspend fun find(
        query: SentRefundQuery,
        resumeBefore: String?,
    ) = finder.find(query, resumeBefore)
}
