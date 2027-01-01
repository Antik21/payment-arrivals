package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.HistoryFloor
import io.github.antik21.arrivals.rpc.PageSize
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import java.time.Instant

// A page of news is short; only a walk that goes on asks for long ones.
private const val NEWS_PAGE = 20

// Entries that cannot be read are kept by name; past this many a walk stays where it is.
private const val MAX_UNREAD = 1000

internal enum class WalkEnd {
    /** Came down to what was read before. */
    Reached,

    /** The history has nothing older. */
    Beginning,

    /** A node, the scan's limits or the list of unread entries stopped it. */
    Stopped,
}

/**
 * One address history read downwards, from the top or from [from], until [stopAt].
 * [floor] says how far back a node that reports the beginning has to reach; [atSlot] is the slot it has to be at.
 * [markUpTo] is the newest slot a later read may stop in.
 */
internal class HistoryWalk(
    private val session: ScanSession,
    private val address: Address,
    private val from: Place?,
    private val stopAt: Mark,
    private val floor: HistoryFloor,
    private val atSlot: Long,
    private val markUpTo: Long,
    private val unread: MutableMap<String, Unread>,
) {
    /** The newest final entry dealt with at [markUpTo] or below, with nothing below it that is not final. */
    var newest: Place? = null
        private set

    /** The oldest entry this walk has dealt with, null before the first. */
    var place: Place? = null
        private set

    /** The walk says nothing about slots from here on: something in them was not final. */
    var unsettledFrom = Long.MAX_VALUE
        private set

    // Whether the entry the walk stands on is not final: a node on another fork does not have it.
    private var loose = false

    /** Something that is not final was in the way, and nothing keeps it: the read is not complete. */
    var missed = false
        private set

    /** Every node answered that it does not know [from]. */
    var lost = false
        private set

    var failure: RpcException? = null
        private set

    /** Whether a node gave the failed request no answer at all. */
    var silent = false
        private set

    private val size = PageSize(session.pageSize)

    suspend fun run(onPage: suspend () -> Unit): WalkEnd {
        val seen = mutableSetOf<String>()
        while (true) {
            val answer = page(seen)
            val page = answer.getOrNull() ?: return failed(answer.exceptionOrNull() as? RpcException)
            session.answered++
            session.silences -= address
            if (page.isEmpty()) {
                // "Nothing older" than such an entry, while an older one was read before, proves nothing.
                if (!loose || stopAt.newest == null) return WalkEnd.Beginning
                missed = true
                return WalkEnd.Stopped
            }
            for (entry in page) {
                val end = stopAt.newest
                if (end != null && (entry.signature == end.signature || entry.slot < end.slot)) return WalkEnd.Reached
                if (session.full || !deal(entry, seen)) break
            }
            onPage()
            if (session.stopped || session.full || unread.size >= MAX_UNREAD) return WalkEnd.Stopped
        }
    }

    private fun failed(error: RpcException?): WalkEnd {
        // A page came, though the end of the history could not be confirmed on it.
        if (session.rpc.unconfirmed) session.answered++
        lost = session.rpc.unknownToAll && (place ?: from) != null
        failure = error
        silent = session.rpc.unanswered.isNotEmpty()
        return WalkEnd.Stopped
    }

    private suspend fun page(seen: Set<String>): Result<List<SignatureInfo>> =
        session.request {
            session.asked++
            val before = place ?: from
            val page =
                size.fetch {
                    val limit = if (before == null) minOf(it, NEWS_PAGE) else it
                    // Whether [from] is final is not kept.
                    val doubted = if (place == null) from != null else loose
                    session.rpc.signatures(address, before?.signature, limit, atSlot, floor, doubted)
                }
            if (page.isNotEmpty() && page.all { it.signature in seen }) {
                throw RpcException.Malformed("History of $address does not advance")
            }
            page
        }

    /** False when the walk must not go past [entry]: the scan has ended. */
    private suspend fun deal(
        entry: SignatureInfo,
        seen: MutableSet<String>,
    ): Boolean {
        if (!seen.add(entry.signature)) return true
        val last = place ?: from
        val rank = if (entry.slot == last?.slot) last.rank + 1 else 0
        // Without a transaction index, newer signatures of a slot get the larger position.
        val position = entry.transactionIndex ?: -rank
        if (!entry.finalized) {
            unsettledFrom = minOf(unsettledFrom, entry.slot)
            newest = null
        }
        if (session.examine(entry, address, position)) {
            unread -= entry.signature
        } else {
            if (session.stopped) return false
            if (entry.finalized) {
                unread[entry.signature] = Unread(entry.signature, entry.slot, position, entry.blockTime)
            } else {
                missed = true
            }
        }
        val dealt = Place(entry.signature, entry.slot, rank)
        // One listed above it would be dropped by the mark, and the next read would go on past it to an older stop.
        if (entry.finalized && newest == null && entry.slot <= minOf(markUpTo, unsettledFrom - 1)) newest = dealt
        loose = !entry.finalized
        place = dealt
        return true
    }
}
