package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import io.github.antik21.arrivals.rpc.UNKNOWN_SIGNATURE

/**
 * One address history in one scan, newest first: finish the unfinished read, then read what is new at the head.
 * Progress is saved after every page, so a rate limit or cancellation never restarts a long read.
 */
internal class HistoryRead(
    private val session: ScanSession,
    private val address: Address,
    state: HistoryState?,
    private val turn: Long,
    minContextSlot: Long,
) {
    private var cursor = state?.cursor
    private var cursorSlot = state?.cursorSlot ?: 0

    private var reachedEnd = false

    private var resume = state?.resume
    private var readOrder = state?.readOrder ?: 0

    // Never ask a node behind the cursor: it would call the cursor unknown.
    private var newestSlot = maxOf(minContextSlot, cursorSlot, resume?.newestSlot ?: 0)

    /** True only when everything newer than the cursor was examined. */
    suspend fun run(): Boolean {
        // Not asked, so it keeps its turn: only what was asked goes to the back of the queue.
        if (session.stopped) return false
        resume?.let {
            walk(it)
            if (!reachedEnd) return false
            reachedEnd = false
        }
        return walk(null)
    }

    private suspend fun walk(start: Resume?): Boolean {
        var progress = start
        var clean = true
        val seen = mutableSetOf<String>()
        while (true) {
            val answer =
                session.request {
                    val page =
                        session.rpc.signatures(address, progress?.before, cursor, session.pageSize, newestSlot)
                    if (page.isNotEmpty() && page.all { it.signature in seen }) {
                        throw RpcException.Malformed("History of $address does not advance")
                    }
                    page
                }
            val page = answer.getOrNull()
            if (page == null) {
                val error = answer.exceptionOrNull()
                val unknown = error is RpcException.NodeError && error.code == UNKNOWN_SIGNATURE
                // Only the head request proves it is the cursor the node does not know.
                if (unknown && progress == null && cursor != null) {
                    cursor = null
                    cursorSlot = 0
                    save(null)
                    continue
                }
                if (error !is RpcException.RateLimited) {
                    readOrder = turn
                    save(progress.takeUnless { unknown })
                }
                return false
            }
            readOrder = turn
            if (page.isEmpty()) {
                progress?.nextCursor?.let {
                    cursor = it
                    cursorSlot = progress.nextCursorSlot
                }
                save(null)
                reachedEnd = true
                return clean
            }
            newestSlot = maxOf(newestSlot, page.maxOf { it.slot })
            for (entry in page) {
                if (!seen.add(entry.signature)) continue
                val next = examine(entry, progress)
                if (next == null) {
                    if (session.stopped) break
                    clean = false
                }
                progress = next ?: progress.after(entry, done = false)
            }
            save(progress)
            if (session.stopped) return false
        }
    }

    private suspend fun examine(
        entry: SignatureInfo,
        progress: Resume?,
    ): Resume? {
        val next = progress.after(entry, done = true)
        // Without a transaction index, newer signatures of a slot get the larger position.
        val done = session.examine(entry, address, entry.transactionIndex ?: -next.rankInSlot)
        return next.takeIf { done }
    }

    private fun Resume?.after(
        entry: SignatureInfo,
        done: Boolean,
    ) = Resume(
        before = entry.signature,
        newestSlot = newestSlot,
        nextCursor = if (done && entry.finalized) this?.nextCursor ?: entry.signature else null,
        nextCursorSlot =
            if (done && entry.finalized) this?.takeIf { it.nextCursor != null }?.nextCursorSlot ?: entry.slot else 0,
        slot = entry.slot,
        rankInSlot = if (entry.slot == this?.slot) rankInSlot + 1 else 0,
    )

    private suspend fun save(progress: Resume?) =
        session.ledger.save(address, HistoryState(cursor, progress, readOrder, cursorSlot))
}
