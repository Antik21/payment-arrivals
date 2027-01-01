package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcException
import java.time.Instant

/**
 * The refund to look for: sent by [sender] from its associated token account to that of [destination], exactly
 * [amount] of [token], with [memo] (see [refundMemo]).
 *
 * Made by [of], so that sender and destination cannot change places. The read goes back to [notBefore], the block
 * time of the refunded transfer, which the refund cannot precede, and ten minutes further; without a block time it
 * is [Instant.EPOCH]. A device clock is never used: running ahead, it would leave the refund unread.
 *
 * [earlierRefunds] must hold the signatures of all earlier refunds: partial refunds of one transfer share the memo, and
 * an earlier equal one whose signature is not known can be taken for the new one. Throws [IllegalArgumentException] for a zero or foreign-decimals
 * [amount], a [destination] equal to [sender], or a blank [memo].
 */
public class SentRefundQuery internal constructor(
    public val sender: Address,
    public val token: Token,
    public val destination: Address,
    public val amount: TokenAmount,
    public val memo: String,
    public val notBefore: Instant,
    earlierRefunds: Set<Signature>,
) {
    public val earlierRefunds: Set<Signature> = earlierRefunds.toSet()

    init {
        require(amount.baseUnits > 0u) { "Refund amount is zero" }
        require(amount.decimals == token.decimals) { "Amount and token decimals differ" }
        require(destination != sender) { "Destination is the sender" }
        require(memo.isNotBlank()) { "Memo is blank" }
    }

    override fun equals(other: Any?): Boolean =
        other is SentRefundQuery &&
            sender == other.sender &&
            token == other.token &&
            destination == other.destination &&
            amount == other.amount &&
            memo == other.memo &&
            notBefore == other.notBefore &&
            earlierRefunds == other.earlierRefunds

    override fun hashCode(): Int =
        listOf(sender, token, destination, amount, memo, notBefore, earlierRefunds).hashCode()

    override fun toString(): String =
        "SentRefundQuery(sender=$sender, token=$token, destination=$destination, amount=${amount.toDecimalString()}, " +
            "memo=$memo, notBefore=$notBefore, earlierRefunds=$earlierRefunds)"

    public companion object {
        /** The refund of [transfer] to [order] that paid [amount] to [destination]. */
        public fun of(
            order: PaymentOrder,
            transfer: ObservedTransfer,
            destination: Address,
            amount: TokenAmount,
            earlierRefunds: Set<Signature>,
        ): SentRefundQuery = of(order, transfer.signature, transfer.blockTime, destination, amount, earlierRefunds)

        /** For a transfer that is no longer at hand, of which the signature and perhaps the block time were kept. */
        public fun of(
            order: PaymentOrder,
            transferSignature: Signature,
            transferBlockTime: Instant?,
            destination: Address,
            amount: TokenAmount,
            earlierRefunds: Set<Signature>,
        ): SentRefundQuery =
            SentRefundQuery(
                sender = order.recipient,
                token = order.token,
                destination = destination,
                amount = amount,
                memo = refundMemo(order, transferSignature),
                notBefore = transferBlockTime ?: Instant.EPOCH,
                earlierRefunds = earlierRefunds,
            )
    }
}

/** A successful transaction that did what was asked. Only [Confirmation.Finalized] is final. */
public class SentRefund(
    public val signature: Signature,
    public val confirmation: Confirmation,
    public val slot: Long,
    public val blockTime: Instant?,
) {
    override fun equals(other: Any?): Boolean =
        other is SentRefund &&
            signature == other.signature &&
            confirmation == other.confirmation &&
            slot == other.slot &&
            blockTime == other.blockTime

    override fun hashCode(): Int = listOf(signature, confirmation, slot, blockTime).hashCode()

    override fun toString(): String =
        "SentRefund(signature=$signature, confirmation=$confirmation, slot=$slot, blockTime=$blockTime)"
}

/**
 * Why a search is not complete. It stopped before the earliest time, at the page limit ([failure] is null) or on an
 * error; or it reached it but could not read the transactions in [unchecked], any of which may be the refund.
 *
 * [resumeBefore] is an opaque versioned cursor for the next call; null means from the newest again. A resumed search
 * does not repeat [unchecked] from earlier calls, so keep them.
 */
public class UnfinishedRead(
    public val resumeBefore: String?,
    public val failure: RpcException?,
    unchecked: Set<Signature> = emptySet(),
) {
    public val unchecked: Set<Signature> = unchecked.toSet()

    override fun equals(other: Any?): Boolean =
        other is UnfinishedRead &&
            resumeBefore == other.resumeBefore &&
            failure == other.failure &&
            unchecked == other.unchecked

    override fun hashCode(): Int = listOf(resumeBefore, failure, unchecked).hashCode()

    override fun toString(): String =
        "UnfinishedRead(resumeBefore=$resumeBefore, failure=$failure, unchecked=$unchecked)"
}

/**
 * What one search saw. Neither case says that a refund was **not** sent: it may not have landed yet, or the node
 * may lack that history. Never send again because of this result alone.
 */
public sealed interface RefundSearch {
    /** Null when this call read the node's history from where it started back to the earliest time of the query. */
    public val unfinished: UnfinishedRead?

    /**
     * At least one transaction matches, newest first; others may exist when [unfinished] is set. Two or more can
     * mean the money was sent twice: show them to a person.
     */
    public class Found(
        refunds: List<SentRefund>,
        override val unfinished: UnfinishedRead?,
    ) : RefundSearch {
        public val refunds: List<SentRefund> = refunds.toList()

        override fun equals(other: Any?): Boolean =
            other is Found && refunds == other.refunds && unfinished == other.unfinished

        override fun hashCode(): Int = listOf(refunds, unfinished).hashCode()

        override fun toString(): String = "Found(refunds=$refunds, unfinished=$unfinished)"
    }

    /** Nothing matched in what was read. This is not "not sent". */
    public class NothingSeen(
        override val unfinished: UnfinishedRead?,
    ) : RefundSearch {
        override fun equals(other: Any?): Boolean = other is NothingSeen && unfinished == other.unfinished

        override fun hashCode(): Int = unfinished.hashCode()

        override fun toString(): String = "NothingSeen(unfinished=$unfinished)"
    }
}
