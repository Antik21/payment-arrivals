package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.movedExactly
import io.github.antik21.arrivals.rpc.PageSize
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import io.github.antik21.arrivals.rpc.UNKNOWN_SIGNATURE
import io.github.antik21.arrivals.rpc.blockTime
import io.github.antik21.arrivals.rpc.parseMemos
import java.time.Duration

private const val MAX_PAGE = 1000
private val CLOCK_MARGIN = Duration.ofMinutes(10)

/**
 * Finds a refund that a wallet signed and sent itself, without telling the signature: it reads the history of the
 * sender's token account for the memo, then checks each candidate's transaction. Anybody can write the memo, so
 * only the transaction counts. One call reads at most [maxPages] pages of [pageSize] signatures, plus one
 * transaction per candidate.
 *
 * **Finding nothing proves nothing** and must not lead to a second refund on its own: the refund may not have
 * landed yet, the node may be behind or keep less history, and a wallet may have changed the memo or the amount.
 */
public class RefundFinder(
    private val rpc: RpcClient,
    private val pageSize: Int = MAX_PAGE,
    private val maxPages: Int = 5,
) {
    init {
        require(pageSize in 1..MAX_PAGE) { "Page size out of range: $pageSize" }
        require(maxPages > 0) { "Page limit is not positive: $maxPages" }
    }

    /**
     * Searches from the newest signature, or goes on from [resumeBefore] (see [UnfinishedRead.resumeBefore]). A
     * node error during the read ends it and is returned in the result, with what was found so far. A transaction
     * the node cannot give is passed over and named in [UnfinishedRead.unchecked].
     * Call it from a background dispatcher.
     *
     * A resumed search looks only at what is older than the cursor: its `unfinished == null` says nothing about
     * newer signatures. Search from the newest again (null) before drawing a conclusion, and whenever a node may
     * have forgotten the cursor: some answer that with an empty page, which reads as the end of history.
     *
     * @throws IllegalArgumentException for a [resumeBefore] that no search returned.
     * @throws RpcException when the node cannot be asked or serves another cluster.
     */
    public suspend fun find(
        query: SentRefundQuery,
        resumeBefore: String? = null,
    ): RefundSearch {
        val cursor = resumeBefore?.let(Cursor::of)
        val rpc = this.rpc.operation()
        rpc.verifyCluster()
        val found = mutableListOf<SentRefund>()
        val unfinished = read(rpc, query, cursor, found)
        return if (found.isEmpty()) {
            RefundSearch.NothingSeen(unfinished)
        } else {
            RefundSearch.Found(found.distinctBy { it.signature }, unfinished)
        }
    }

    private suspend fun read(
        rpc: RpcClient,
        query: SentRefundQuery,
        from: Cursor?,
        found: MutableList<SentRefund>,
    ): UnfinishedRead? {
        val account = associatedTokenAddress(query.sender, query.token.mint)
        val oldest = query.notBefore.minus(CLOCK_MARGIN)
        var before = from?.before
        // A node behind what was already seen would answer an empty page, as if history ended there.
        var newestSlot = from?.newestSlot ?: 0
        val unchecked = mutableSetOf<String>()

        fun stopped(failure: RpcException?) =
            UnfinishedRead(before?.let { Cursor(newestSlot, it).toString() }, failure, unchecked)

        fun finished() = if (unchecked.isEmpty()) null else UnfinishedRead(null, null, unchecked)
        val size = PageSize(pageSize)
        try {
            repeat(maxPages) {
                val page = size.fetch { rpc.signatures(account, before, until = null, it, newestSlot) }
                if (page.isEmpty()) return finished()
                newestSlot = maxOf(newestSlot, page.maxOf { it.slot })
                for (entry in page) {
                    if (entry.blockTime?.isBefore(oldest) == true) return finished()
                    try {
                        check(rpc, query, entry)?.let(found::add)
                    } catch (e: RpcException) {
                        if (e is RpcException.RateLimited || e is RpcException.Unreachable) throw e
                        unchecked += entry.signature
                    }
                    before = entry.signature
                }
            }
        } catch (e: RpcException) {
            val forgotten = e is RpcException.NodeError && e.code == UNKNOWN_SIGNATURE
            return if (forgotten) UnfinishedRead(null, e, unchecked) else stopped(e)
        }
        return stopped(null)
    }

    /** Where to go on, and the slot a node must have reached to be asked. */
    private class Cursor(
        val newestSlot: Long,
        val before: String,
    ) {
        override fun toString() = "$newestSlot:$before"

        companion object {
            fun of(text: String): Cursor {
                val slot = text.substringBefore(':', "").toLongOrNull()
                val before = text.substringAfter(':')
                require(slot != null && before.isNotBlank()) { "Not a cursor of a search: $text" }
                return Cursor(slot, before)
            }
        }
    }

    private suspend fun check(
        rpc: RpcClient,
        query: SentRefundQuery,
        entry: SignatureInfo,
    ): SentRefund? {
        if (entry.failed || entry.signature in query.exclude) return null
        if (entry.memo?.let(::parseMemos)?.contains(query.memo) != true) return null
        val (matches, blockTime) =
            rpc.transaction(entry.signature, entry.slot) { transaction ->
                val moved =
                    movedExactly(
                        transaction,
                        entry.signature,
                        query.sender,
                        query.destination,
                        query.token.mint,
                        query.amount,
                    )
                moved to transaction.blockTime()
            }
        if (!matches) return null
        val confirmation = if (entry.finalized) Confirmation.Finalized else Confirmation.Confirmed
        return SentRefund(entry.signature, confirmation, entry.slot, blockTime ?: entry.blockTime)
    }
}

/**
 * The memo [RefundBuilder] puts on a refund of the transfer [transferSignature] for [order]: what to search for.
 * A long order id is cut; the memo is public on chain.
 */
public fun refundMemo(
    order: PaymentOrder,
    transferSignature: String,
): String {
    // The signature keeps equal refunds of two transfers apart; the cut keeps any order id within a packet.
    val cut = order.id.take(MEMO_ID_CHARS)
    val id = if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    return "refund:$id:$transferSignature"
}

private const val MEMO_ID_CHARS = 64
