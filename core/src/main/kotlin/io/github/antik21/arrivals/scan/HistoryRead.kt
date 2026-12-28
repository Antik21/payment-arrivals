package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.HistoryFloor
import io.github.antik21.arrivals.rpc.Node
import io.github.antik21.arrivals.rpc.PageSize
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.SignatureInfo
import java.time.Instant

/**
 * One address history in one scan, newest first: finish the unfinished read, then read what is new at the head.
 * Progress is saved after every page, so a rate limit or cancellation never restarts a long read.
 *
 * [floorSlot] and [oldestThatMatters] say how far back the node has to reach; [avoid] are nodes not to ask.
 */
internal class HistoryRead(
    private val session: ScanSession,
    private val address: Address,
    state: HistoryState?,
    private val turn: Long,
    minContextSlot: Long,
    private val oldestThatMatters: Instant,
    private val floorSlot: Long = state?.cursorSlot ?: 0,
    private val avoid: Set<Node> = emptySet(),
    private val persist: suspend (HistoryState) -> Unit,
) {
    private var cursor = state?.cursor
    private var cursorSlot = state?.cursorSlot ?: 0

    private var reachedEnd = false
    private val size = PageSize(session.pageSize)

    private var resume = state?.resume
    private var readOrder = state?.readOrder ?: 0

    // Never ask a node behind the cursor: it would call the cursor unknown.
    private var newestSlot = maxOf(minContextSlot, cursorSlot, resume?.newestSlot ?: 0)

    /** After a failed [run], the nodes that cannot take this read further, whatever they are asked next time. */
    var unable: Set<Node> = emptySet()
        private set

    /** What ended a failed [run], unless it was its share of transactions. */
    var failure: RpcException? = null
        private set

    /** Whether a node gave the failed request no answer at all. */
    var silent = false
        private set

    /** After a failed [run], that only its share of transactions stopped it. */
    val cut: Boolean get() = failure == null && !session.stopped && session.full

    /** True only when everything newer than the cursor was examined. */
    suspend fun run(): Boolean {
        // Not asked, so it keeps its turn: only what was asked goes to the back of the queue.
        if (session.stopped || session.full) return false
        resume?.let {
            walk(it)
            if (!reachedEnd) return false
            reachedEnd = false
        }
        val proven = session.finalizedSlot()
        if (session.stopped) return false
        return walk(null, proven)
    }

    private suspend fun walk(
        start: Resume?,
        proven: Long = 0,
    ): Boolean {
        var progress = start
        var clean = true
        val seen = mutableSetOf<String>()
        while (true) {
            val answer = page(progress, seen, if (progress == null) maxOf(newestSlot, proven) else newestSlot)
            val page = answer.getOrNull()
            if (page == null) {
                val error = answer.exceptionOrNull()
                unable = session.rpc.unable.toSet()
                // A page came, though the end of the history could not be confirmed on it.
                if (session.rpc.unconfirmed) session.answered++
                // Deleted only on every node's word: one that has lost it must not undo what another has read.
                if (session.rpc.unknownToAll && (progress != null || cursor != null)) {
                    if (progress == null) cursor = null else progress = null
                    seen.clear()
                    save(progress)
                    continue
                }
                failure = error as? RpcException
                silent = session.rpc.unanswered.isNotEmpty()
                return false
            }
            session.answered++
            session.silences -= address
            readOrder = turn
            if (page.isEmpty()) {
                progress?.nextCursor?.let {
                    cursor = it
                    cursorSlot = progress.nextCursorSlot
                }
                // Nothing below this slot is left to read, even where nothing was found to stand on.
                if (start == null && clean) cursorSlot = maxOf(cursorSlot, proven)
                save(null)
                reachedEnd = true
                return clean
            }
            newestSlot = maxOf(newestSlot, page.maxOf { it.slot })
            for (entry in page) {
                if (session.full) break
                if (!seen.add(entry.signature)) continue
                val next = examine(entry, progress)
                if (next == null) {
                    if (session.stopped) break
                    clean = false
                }
                progress = next ?: progress.after(entry, done = false)
            }
            save(progress)
            if (session.stopped || session.full) return false
        }
    }

    private suspend fun page(
        progress: Resume?,
        seen: Set<String>,
        atSlot: Long,
    ): Result<List<SignatureInfo>> =
        session.request {
            val floor = HistoryFloor(floorSlot, oldestThatMatters)
            val page =
                size.fetch { session.rpc.signatures(address, progress?.before, cursor, it, atSlot, floor, avoid) }
            if (page.isNotEmpty() && page.all { it.signature in seen }) {
                throw RpcException.Malformed("History of $address does not advance")
            }
            page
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

    private suspend fun save(progress: Resume?) = persist(HistoryState(cursor, progress, readOrder, cursorSlot))
}
