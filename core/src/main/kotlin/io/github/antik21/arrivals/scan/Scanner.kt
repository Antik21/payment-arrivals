package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.Node
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/**
 * Reads what arrived for the given orders and keeps it in [store].
 *
 * Histories are read least recently read first, and the order survives restarts with the store. A long history is
 * read page by page of [pageSize] and resumed where a rate limit, a silent node or cancellation stopped it; its
 * order stays incomplete until the read has closed the gap. Cursors move only over finalized, examined signatures.
 *
 * A rate limit, or a request that got no answer at all, ends the requests of that scan: what was not asked is
 * incomplete. With several nodes (see [RpcClient]) that happens only once none is left to ask. An error a node did
 * answer about one address does not stop the others. Addresses keep their turn
 * until asked, and a status check or history that ended a scan goes after the rest in the next one.
 *
 * A stored position in a history is given up only when every node answers that it does not know it. A node that
 * cannot go on from it reads the address from the top beside it: what it finds counts, and the position is replaced
 * only by a read whose end is confirmed. One scan reads at most 500 transactions of histories. Every history gets
 * an equal share of them first, so a long one cannot keep new payments of the others unseen; what is left goes to
 * the long ones, and the next scan goes on from there.
 *
 * A node that gave no answer for a transaction is not asked for it again where it is met, other nodes are: unless
 * one of them has it, its order stays incomplete and the cursor does not pass it. One such transaction is put to
 * every node again per scan, in turn, after everything else; while any hangs, scans report that failure and take its
 * timeout. A new instance finds them again, at the cost of one scan each.
 *
 * "Nothing older" from a node is believed only if its history reaches back to the slot read before, or else to an
 * hour before the oldest order was made (`getFirstAvailableBlock`, `getBlockTime`). A node that keeps less, or does
 * not answer these, lists what it has and leaves the order incomplete. With several nodes the node also has to know
 * the signature the read stands at. Public addresses are often balancers over several backends, which one address
 * does not tell apart: a backend that keeps less than the one asked about the first block can hide a payment.
 *
 * Limits: a history page that always hangs keeps newer entries of that address unread. With more than 256 unsettled
 * transfers (dropped ones stay among them), a status batch that always hangs keeps later ones unchecked. A caller
 * that cancels each scan before the client's timeout may never get past whatever hangs first.
 *
 * A transfer that is not finalized is judged by its own signature, never by its absence from a history. A scan that
 * did not learn the status of a stored one leaves its order incomplete, even though it is still counted. One that a
 * node finalized past its slot does not know stops counting and is asked about again by every scan. A node with holes
 * in its ledger can still hide a payment never seen before: the library cannot tell that from a complete history.
 * Nor can it when one address leads to backends that keep different amounts of history. An order made with a device
 * clock more than an hour fast can be judged against too short a history.
 * One instance per store; concurrent calls to [scan] run one after another. Call it from a background dispatcher.
 */
public class Scanner(
    private val rpc: RpcClient,
    private val store: ScanStore,
    private val pageSize: Int = DEFAULT_PAGE,
) {
    private val mutex = Mutex()

    private val unanswered = Unanswered()

    private val sides = mutableMapOf<Address, MutableMap<Node, Side>>()
    private val silences = mutableMapOf<Address, Silence>()

    // Whatever ends a scan goes last in the next one, so that it cannot shut the other steps out of every scan.
    private var steps = Step.entries.toList()

    init {
        require(pageSize in 1..MAX_PAGE) { "Page size out of range: $pageSize" }
    }

    /**
     * Polls once. Pass every order that can still change or be matched by hand, not only the unpaid ones.
     *
     * RPC trouble does not throw: it is reported in the result. Errors of [store] are thrown.
     *
     * A scan can take long, mostly when the node is slow. What a complete order says is known as of the **start**
     * of this call at best: stamp freshness with the time read before calling, never after.
     * Waiting before the next call, including after a rate limit, is up to the caller.
     */
    public suspend fun scan(orders: List<PaymentOrder>): ScanReport =
        mutex.withLock {
            val stored = store.transfers()
            val arrived = stored.filter { it.confirmation != Confirmation.Dropped }
            val nodes = rpc.operation()
            try {
                nodes.verifyCluster()
            } catch (e: RpcException) {
                return@withLock ScanReport(arrived, orders.map { it.id }.toSet(), emptyList(), false, listOf(e))
            }
            poll(nodes, orders.sortedByDescending { it.createdAt }, stored)
        }

    private suspend fun poll(
        rpc: RpcClient,
        orders: List<PaymentOrder>,
        stored: List<ObservedTransfer>,
    ): ScanReport {
        val unsettled = stored.filter { it.confirmation != Confirmation.Finalized }
        val recipients = (orders.map { it.recipient } + unsettled.map { it.recipient }).toSet()
        val session = ScanSession(rpc, recipients, Ledger(store, stored), pageSize, unanswered, silences)
        val accounts = orders.map { associatedTokenAddress(it.recipient, it.token.mint) }.toSet()
        // Nothing of an order can have landed before it was made; the margin is for the two clocks.
        val oldest = LinkedHashMap<Address, Instant>()
        orders.forEach { oldest[it.reference] = it.createdAt - CLOCK_MARGIN }
        orders.forEach {
            val account = associatedTokenAddress(it.recipient, it.token.mint)
            oldest.merge(account, it.createdAt - CLOCK_MARGIN, ::minOf)
        }
        val complete = run(session, oldest)
        // Stored before this scan and not finalized: without its status nothing says it is still on the chain.
        val before = unsettled.map { it.signature }.toSet()
        val doubtful =
            session.ledger
                .unsettled()
                .filter { it.signature in before && it.signature !in session.checked }
                .flatMap { it.foundVia + it.accountKeys }
                .toSet()
        return ScanReport(
            transfers = session.ledger.transfers,
            incompleteOrders =
                orders.filter { it.reference !in complete || it.reference in doubtful }.map { it.id }.toSet(),
            disappeared = session.ledger.disappeared,
            strayScanComplete = complete.containsAll(accounts),
            failures = session.failures + rpc.foreignNodes,
        )
    }

    /** Returns the addresses whose histories and second reads were all done. */
    private suspend fun run(
        session: ScanSession,
        addresses: Map<Address, Instant>,
    ): Set<Address> {
        var complete = emptySet<Address>()
        var blocking: Step? = null
        for (step in steps) {
            val wasStopped = session.stopped
            when (step) {
                Step.Statuses -> session.checkUnsettled()
                Step.Histories -> complete = read(session, addresses)
                Step.Retry -> session.retryUnanswered()
            }
            if (!wasStopped && session.stopped && !session.lostTransaction) blocking = step
        }
        blocking?.let { steps = steps - it + it }
        return complete - session.unread
    }

    private suspend fun read(
        session: ScanSession,
        addresses: Map<Address, Instant>,
    ): Set<Address> {
        val pending = session.ledger.confirmed()
        sides.keys.retainAll(addresses.keys)
        val states = addresses.keys.associateWith { store.history(it) }
        var turn = states.values.maxOfOrNull { it?.readOrder ?: 0 } ?: 0
        val reads =
            states.entries.sortedBy { it.value?.readOrder ?: 0 }.associate { (address, state) ->
                val pendingSlot = pending.filter { address in it.foundVia }.maxOfOrNull { it.slot } ?: 0
                val oldest = addresses.getValue(address)
                address to AddressRead(session, address, state, ++turn, pendingSlot, oldest, sides)
            }
        // Everybody gets a share first; what is left then goes to the long histories.
        val share = session.share(reads.size + sides.values.sumOf { it.size })
        val complete = reads.filterValues { it.run(share) }.keys.toMutableSet()
        reads.forEach { (address, read) ->
            if (read.cut && read.run(MAX_TRANSACTIONS)) complete += address
        }
        return complete
    }

    private enum class Step { Statuses, Histories, Retry }

    private companion object {
        val CLOCK_MARGIN: Duration = Duration.ofHours(1)
        const val DEFAULT_PAGE = 100
        const val MAX_PAGE = 1000
    }
}
