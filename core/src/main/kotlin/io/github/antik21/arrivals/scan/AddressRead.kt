package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.Node
import io.github.antik21.arrivals.rpc.RpcException
import java.time.Instant

/** One node's own read from the top, made beside a stored position that it cannot take further. */
internal class Side(
    var state: HistoryState,
) {
    /** Its end was not proven, so it can only tell what is new and never replaces the stored position. */
    var unproven = false
}

/**
 * The stored position of an address is never given up for one node's sake: a node that cannot go on from it reads
 * from the top beside it, each one for itself, since another may not know where it stands either. What a side read
 * finds counts; it replaces the position only once its end is proven. [sides] outlive scans and are lost with the
 * process, which only costs reading again.
 *
 * This is also the only place that says when an address has had its turn.
 */
internal class AddressRead(
    private val session: ScanSession,
    private val address: Address,
    private val stored: HistoryState?,
    private val turn: Long,
    private val minContextSlot: Long,
    private val oldestThatMatters: Instant,
    private val sides: MutableMap<Address, MutableMap<Node, Side>>,
) {
    private var current = stored
    private var answeredBefore = 0
    private val failed = mutableListOf<HistoryRead>()

    /** A read stopped at its share of transactions: [run] again gets further, if any are left. */
    var cut = false
        private set

    /** True only when everything newer than the cursor was examined. Each read gets [share] transactions. */
    suspend fun run(share: Int): Boolean {
        answeredBefore = session.answered
        cut = false
        failed.clear()
        val complete = readAll(share)
        takeTurn()
        return complete
    }

    private suspend fun readAll(share: Int): Boolean {
        // First, so that a node's share of requests is not spent on asking it again for what it cannot do.
        for ((node, side) in sides[address].orEmpty().toList()) {
            if (beside(node, side, share)) return true
        }
        val main =
            read(current, emptySet()) {
                session.ledger.save(address, it)
                current = it
            }
        if (finished(main, share)) {
            sides.remove(address)
            return true
        }
        // A read that began at the top needs no second one beside it.
        if (stored?.cursor == null && stored?.resume == null) return false
        for (node in main.unable) {
            val known = sides.getOrPut(address) { mutableMapOf() }
            if (node in known) continue
            val side = Side(HistoryState(null, null, turn, stored.cursorSlot))
            known[node] = side
            if (beside(node, side, share)) return true
        }
        return false
    }

    private suspend fun finished(
        read: HistoryRead,
        share: Int,
    ): Boolean {
        session.allow(share)
        if (read.run()) return true
        cut = cut || read.cut
        if (read.failure != null) failed += read
        return false
    }

    /** True when the side read reached a proven end and its position replaced the stored one. */
    private suspend fun beside(
        node: Node,
        side: Side,
        share: Int,
    ): Boolean {
        val read =
            read(side.state, session.rpc.allBut(setOf(node))) {
                // The transfers first: a position ahead of them would pass them by.
                session.ledger.save()
                side.state = it
            }
        if (finished(read, share)) {
            if (side.unproven) return false
            session.ledger.save(address, side.state)
            current = side.state
            sides.remove(address)
            return true
        }
        // What it has listed to the end is not listed again.
        val resume = side.state.resume
        if (read.unable.isNotEmpty() && resume?.nextCursor != null) {
            side.state = side.state.copy(cursor = resume.nextCursor, cursorSlot = resume.nextCursorSlot, resume = null)
            side.unproven = true
        }
        return false
    }

    /**
     * An address that got a page goes to the back. One that got nothing keeps its turn if others did before it: the
     * failure may be a node's share running out, and passing would put it behind them for ever.
     */
    private suspend fun takeTurn() {
        val served = session.answered > answeredBefore
        val first = answeredBefore == 0
        val silent = failed.any { it.silent }
        // A silence that ends the scan costs the others theirs, so such an address stays behind twice as long each time.
        if (!served && silent && first) session.silences.getOrPut(address) { Silence() }.again()
        val refused = !silent && failed.all { it.failure is RpcException.RateLimited }
        val passes = silent && session.stopped && session.silences[address]?.passOver() == true
        val moves = served || (!refused && (first || passes))
        if (!moves || current?.readOrder == turn) return
        val state = (current ?: HistoryState(null, null, 0, 0)).copy(readOrder = turn)
        session.ledger.save(address, state)
        current = state
    }

    private fun read(
        from: HistoryState?,
        avoid: Set<Node>,
        persist: suspend (HistoryState) -> Unit,
    ) = HistoryRead(
        session,
        address,
        from,
        turn,
        minContextSlot,
        oldestThatMatters,
        current?.cursorSlot ?: 0,
        avoid,
        persist,
    )
}
