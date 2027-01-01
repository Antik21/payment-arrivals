package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.deriveTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.movedExactly
import io.github.antik21.arrivals.rpc.PageSize
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import io.github.antik21.arrivals.rpc.UNKNOWN_SIGNATURE
import io.github.antik21.arrivals.rpc.blockTime
import io.github.antik21.arrivals.rpc.parseMemos
import kotlinx.coroutines.withContext
import java.time.Duration

private const val MAX_PAGE = 1000
private const val DEFAULT_PAGES = 5
private const val CURSOR_VERSION = "1"
private val CLOCK_MARGIN = Duration.ofMinutes(10)

/**
 * Finds a refund that a wallet signed and sent itself, without telling the signature: it reads the history of the
 * sender's token account for the memo, then checks each candidate's transaction. Anybody can write the memo, so
 * only the transaction counts. One call reads at most [maxPages] pages of 1000 signatures, plus one transaction per
 * candidate.
 *
 * **Finding nothing proves nothing** and must not lead to a second refund on its own: the refund may not have
 * landed yet, the node may be behind or keep less history, and a wallet may have changed the memo or the amount.
 */
public class RefundFinder internal constructor(
    private val rpc: RpcClient,
    private val pageSize: Int,
    private val maxPages: Int,
) {
    /** Works on the dispatcher of [rpc]. */
    public constructor(rpc: RpcClient, maxPages: Int = DEFAULT_PAGES) : this(rpc, MAX_PAGE, maxPages)

    init {
        require(pageSize in 1..MAX_PAGE) { "Page size out of range: $pageSize" }
        require(maxPages > 0) { "Page limit is not positive: $maxPages" }
    }

    /**
     * Searches from the newest signature, or goes on from [resumeBefore] (see [UnfinishedRead.resumeBefore]). As a
     * scan, it does not throw for RPC trouble: that ends the search and is in [UnfinishedRead.failure], with what was
     * found so far. A transaction the node cannot give is passed over and named in [UnfinishedRead.unchecked].
     *
     * A resumed search looks only at what is older than the cursor: its `unfinished == null` says nothing about
     * newer signatures. Search from the newest again (null) before drawing a conclusion, and whenever a node may
     * have forgotten the cursor: some answer that with an empty page, which reads as the end of history.
     * A [resumeBefore] this version cannot read, corrupt or stored by another one, is taken as null.
     */
    public suspend fun find(
        query: SentRefundQuery,
        resumeBefore: String? = null,
    ): RefundSearch = withContext(rpc.dispatcher) { search(query, resumeBefore?.let(Cursor::of)) }

    private suspend fun search(
        query: SentRefundQuery,
        cursor: Cursor?,
    ): RefundSearch {
        val rpc = this.rpc.operation()
        try {
            rpc.verifyCluster()
        } catch (e: RpcException) {
            return RefundSearch.NothingSeen(UnfinishedRead(cursor?.toString(), e))
        }
        val found = mutableListOf<SentRefund>()
        val unfinished = read(rpc, query, cursor, found)
        return if (found.isEmpty()) {
            RefundSearch.NothingSeen(unfinished)
        } else {
            RefundSearch.Found(found.distinctBy { it.signature.base58 }, unfinished)
        }
    }

    private suspend fun read(
        rpc: RpcClient,
        query: SentRefundQuery,
        from: Cursor?,
        found: MutableList<SentRefund>,
    ): UnfinishedRead? {
        val account = deriveTokenAddress(query.sender, query.token.mint)
        val oldest = query.notBefore.minus(CLOCK_MARGIN)
        var before = from?.before
        // A node behind what was already seen would answer an empty page, as if history ended there.
        var newestSlot = from?.newestSlot ?: 0
        val unchecked = mutableSetOf<Signature>()

        fun stopped(failure: RpcException?) =
            UnfinishedRead(before?.let { Cursor(newestSlot, it).toString() }, failure, unchecked)

        fun finished() = if (unchecked.isEmpty()) null else UnfinishedRead(null, null, unchecked)
        val size = PageSize(pageSize)
        try {
            repeat(maxPages) {
                val page = size.fetch { rpc.signatures(account, before, it, newestSlot) }
                if (page.isEmpty()) return finished()
                newestSlot = maxOf(newestSlot, page.maxOf { it.slot })
                for (entry in page) {
                    if (entry.blockTime?.isBefore(oldest) == true) return finished()
                    try {
                        check(rpc, query, entry)?.let(found::add)
                    } catch (e: RpcException) {
                        if (e is RpcException.RateLimited || e is RpcException.Unreachable) throw e
                        unchecked += Signature(entry.signature)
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
        override fun toString() = "$CURSOR_VERSION:$newestSlot:$before"

        companion object {
            fun of(text: String): Cursor? {
                val parts = text.split(':')
                if (parts.size != 3 || parts[0] != CURSOR_VERSION) return null
                val slot = parts[1].toLongOrNull() ?: return null
                return parts[2].takeIf { it.isNotBlank() }?.let { Cursor(slot, it) }
            }
        }
    }

    private suspend fun check(
        rpc: RpcClient,
        query: SentRefundQuery,
        entry: SignatureInfo,
    ): SentRefund? {
        if (entry.failed || Signature(entry.signature) in query.earlierRefunds) return null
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
        return SentRefund(Signature(entry.signature), confirmation, entry.slot, blockTime ?: entry.blockTime)
    }
}

/**
 * The memo [RefundBuilder] puts on a refund of the transfer [transferSignature] for [order]: what to search for.
 * A long order id is cut; the memo is public on chain.
 */
public fun refundMemo(
    order: PaymentOrder,
    transferSignature: Signature,
): String {
    // The signature keeps equal refunds of two transfers apart; the cut keeps any order id within a packet.
    val cut = order.id.take(MEMO_ID_CHARS)
    val id = if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    return "refund:$id:$transferSignature"
}

private const val MEMO_ID_CHARS = 64
