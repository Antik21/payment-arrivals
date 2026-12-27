package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.rpc.RpcException
import java.time.Instant

/**
 * The refund to look for: sent by [sender] from its associated token account to that of [destination], exactly
 * [amount] of [token], with [memo] (see [refundMemo]).
 *
 * The read goes back to [notBefore] and ten minutes further. Pass the block time of the refunded transfer
 * ([io.github.antik21.arrivals.detect.ObservedTransfer.blockTime]), which the refund cannot precede, not the
 * device clock: with a clock running ahead the refund is left unread and the search still looks complete. Without
 * a block time pass [Instant.EPOCH].
 *
 * [exclude] must hold the signatures of all earlier refunds: partial refunds of one transfer share the memo, and
 * an earlier equal one whose signature is not known can be taken for the new one. Throws [IllegalArgumentException] for a zero or foreign-decimals
 * [amount], a [destination] equal to [sender], or a blank [memo].
 */
public data class SentRefundQuery(
    val sender: Address,
    val token: Token,
    val destination: Address,
    val amount: TokenAmount,
    val memo: String,
    val notBefore: Instant,
    val exclude: Set<String> = emptySet(),
) {
    init {
        require(amount.baseUnits > 0u) { "Refund amount is zero" }
        require(amount.decimals == token.decimals) { "Amount and token decimals differ" }
        require(destination != sender) { "Destination is the sender" }
        require(memo.isNotBlank()) { "Memo is blank" }
    }
}

/** A successful transaction that did what was asked. Only [Confirmation.Finalized] is final. */
public data class SentRefund(
    val signature: String,
    val confirmation: Confirmation,
    val slot: Long,
    val blockTime: Instant?,
)

/**
 * Why a search is not complete. It stopped before the earliest time, at the page limit ([failure] is null) or on an
 * error; or it reached it but could not read the transactions in [unchecked], any of which may be the refund.
 *
 * [resumeBefore] is an opaque cursor for the next call; null means from the newest again. A resumed search does not
 * repeat [unchecked] from earlier calls, so keep them.
 */
public data class UnfinishedRead(
    val resumeBefore: String?,
    val failure: RpcException?,
    val unchecked: Set<String> = emptySet(),
)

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
    public data class Found(
        val refunds: List<SentRefund>,
        override val unfinished: UnfinishedRead?,
    ) : RefundSearch

    /** Nothing matched in what was read. This is not "not sent". */
    public data class NothingSeen(
        override val unfinished: UnfinishedRead?,
    ) : RefundSearch
}
