package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.HistoryFloor
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import java.time.Instant

// A history that always grows faster than it is read would otherwise collect gaps without end.
private const val MAX_GAPS = 4

/** One of the two reads of an address, which take turns separately. */
internal data class ReadKey(
    val address: Address,
    val top: Boolean,
)

/**
 * One address history in one scan. [top] looks at what is new, whatever is left unread further down; [below] asks
 * again for what could not be read and closes the gaps. Only both together say that a history was read completely.
 * Progress is saved after every page.
 */
internal class AddressRead(
    private val session: ScanSession,
    private val address: Address,
    stored: HistoryState?,
    private val nextTurn: () -> Long,
    private val minContextSlot: Long,
    private val oldestThatMatters: Instant,
) {
    var state = stored ?: HistoryState()
        private set

    private var looked = false
    private var doubtful = false

    /** A read stopped at its share of transactions: [below] gets further, if any are left. */
    var cut = false
        private set

    val unfinished: Boolean get() = state.gaps.isNotEmpty() || state.unread.isNotEmpty()

    val complete: Boolean get() = looked && !doubtful && !unfinished

    /** Reads from the newest entry down to what was read before. */
    suspend fun top(share: Int) =
        turn(ReadKey(address, top = true), share) {
            // Read first: what is listed afterwards covers every slot up to it.
            val proven = session.finalizedSlot()
            if (session.stopped) return@turn null
            val older = state.gaps
            val unread = unreadByName()
            // A gap with nowhere to stop at is read through, down to the next mark that has.
            val marked = older.dropWhile { it.top.newest == null }
            val stopAt = marked.firstOrNull()?.top ?: state.done
            val walk = walk(null, stopAt, maxOf(minContextSlot, proven), unread, markUpTo = proven)

            fun covered() = Mark(proven).under(walk.unsettledFrom, walk.newest)

            fun withGap() = walk.place?.let { listOf(Gap(covered(), it)) + older.take(MAX_GAPS - 1) } ?: older
            val end = walk.run { save(state.copy(gaps = withGap(), unread = unread.values.toList())) }
            val merged =
                when {
                    end == WalkEnd.Stopped -> {
                        state.copy(gaps = withGap())
                    }

                    end == WalkEnd.Reached && marked.isNotEmpty() -> {
                        val top = covered().over(marked.first().top)
                        state.copy(gaps = listOf(marked.first().copy(top = top)) + marked.drop(1))
                    }

                    else -> {
                        state.copy(done = covered().over(state.done), gaps = emptyList())
                    }
                }
            save(merged.copy(unread = unread.values.toList()))
            looked = end != WalkEnd.Stopped || walk.place != null
            walk
        }

    /** Asks again for the unread entries, then reads downwards from the newest gap. */
    suspend fun below(share: Int) =
        turn(ReadKey(address, top = false), share) {
            retryUnread()
            var walk: HistoryWalk? = null
            while (state.gaps.isNotEmpty() && !session.stopped && !session.full) {
                val gap = state.gaps.first()
                val older = state.gaps.drop(1)
                val marked = older.dropWhile { it.top.newest == null }
                val next = marked.firstOrNull()
                val unread = unreadByName()
                val atSlot = maxOf(gap.top.slot, gap.bottom.slot)
                val current = walk(gap.bottom, next?.top ?: state.done, atSlot, unread, gap.top.slot).also { walk = it }

                // Another view of the chain may hold an entry that is not final below where the gap began.
                fun top() = gap.top.under(current.unsettledFrom, current.newest)

                val end =
                    current.run {
                        val lower = Gap(top(), current.place ?: gap.bottom)
                        save(state.copy(gaps = listOf(lower) + older, unread = unread.values.toList()))
                    }
                doubtful = doubtful || current.missed
                val closed =
                    when {
                        end == WalkEnd.Stopped -> {
                            null
                        }

                        end == WalkEnd.Reached && next != null -> {
                            val merged = Gap(top().over(next.top), next.bottom)
                            state.copy(gaps = listOf(merged) + marked.drop(1))
                        }

                        else -> {
                            state.copy(done = top().over(state.done), gaps = emptyList())
                        }
                    }
                if (closed == null) {
                    // Nothing can go on from there: the top reads that stretch again.
                    if (current.lost) {
                        save(state.copy(gaps = state.gaps.drop(1)))
                        doubtful = true
                    }
                    break
                }
                save(closed.copy(unread = unread.values.toList()))
            }
            walk
        }

    private suspend fun retryUnread() {
        for (entry in state.unread) {
            if (session.stopped || session.full) return
            val found = SignatureInfo(entry.signature, entry.slot, false, true, entry.blockTime, null, null)
            if (session.examine(found, address, entry.position)) {
                save(state.copy(unread = state.unread - entry))
            } else if (!session.stopped) {
                // To the back, so that one that never answers cannot use up every share.
                save(state.copy(unread = state.unread - entry + entry))
            }
        }
    }

    private fun unreadByName() = LinkedHashMap(state.unread.associateBy { it.signature })

    private fun walk(
        from: Place?,
        stopAt: Mark,
        atSlot: Long,
        unread: MutableMap<String, Unread>,
        markUpTo: Long,
    ): HistoryWalk {
        val floor = HistoryFloor(state.done.slot, oldestThatMatters)
        return HistoryWalk(session, address, from, stopAt, floor, atSlot, markUpTo, unread)
    }

    /**
     * Runs one read. It goes to the back if it got something, or was asked first of all in the scan: what a node
     * answers in a scan may be its first request only. Otherwise it keeps its turn, as the failure may be a node's
     * share running out, and passing would put it behind the others for ever.
     */
    private suspend fun turn(
        key: ReadKey,
        share: Int,
        read: suspend () -> HistoryWalk?,
    ) {
        session.allow(share)
        // Not asked, so it keeps its turn.
        if (session.stopped || (session.full && share < MAX_TRANSACTIONS)) return
        val asked = session.asked
        val answered = session.answered
        val received = session.received
        val walk = read()
        doubtful = doubtful || walk?.missed == true
        cut = cut || (walk?.failure == null && !session.stopped && session.full)
        // One page, then the scan ended before any entry of it, or the end it showed, was dealt with: no progress.
        val wasted =
            session.stopped &&
                walk?.place == null &&
                (walk?.failure == null || session.rpc.unconfirmed) &&
                session.answered == answered + 1
        val served = (session.answered > answered && !wasted) || session.received > received
        val first = asked == 0
        val silent = walk?.silent == true
        // A silence that ends the scan costs the others theirs, so such a read stays behind twice as long each time.
        if (!served && silent && first) session.silences.getOrPut(address) { Silence() }.again()
        val refused = !silent && walk?.failure is RpcException.RateLimited
        val passes = silent && session.stopped && session.silences[address]?.passOver() == true
        if (served || (first && wasted) || (!refused && (first || passes))) {
            save(if (key.top) state.copy(topTurn = nextTurn()) else state.copy(belowTurn = nextTurn()))
        }
    }

    private suspend fun save(next: HistoryState) {
        if (next == state) return
        // Work left behind waits for its first turn from now, not from the beginning of time.
        val begins = !unfinished && (next.gaps.isNotEmpty() || next.unread.isNotEmpty())
        state = if (begins) next.copy(belowTurn = nextTurn()) else next
        session.ledger.save(address, state)
    }
}
