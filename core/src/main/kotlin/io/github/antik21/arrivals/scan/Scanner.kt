package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.deriveTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.ReconciliationResult
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/**
 * Reads what arrived for the given orders and keeps it in [store].
 *
 * A store belongs to the cluster of the client that first wrote it: [scan], [stored] and [close] throw
 * [StoreClusterException] with a client of another one, and change nothing.
 *
 * A stored entry this version cannot read, corrupt or of another format, is deleted together with every reading
 * position, and the histories are read again; until then their orders are not complete.
 *
 * Every scan reads each history from the newest entry down to what was read before. Entries that could not be read
 * and stretches a cut-short scan left unlisted are read after that: they decide whether an order is complete, never
 * whether a new payment is seen. One scan reads at most 500 transactions of histories, shared between them, and
 * what is left goes on in the next one. Nothing is marked as read past an entry that is not finalized.
 *
 * A rate limit, or a request that got no answer at all, ends the requests of that scan: what was not asked is
 * incomplete. With several nodes (see [RpcClient]) that happens only once none is left to ask. An error a node did
 * answer about one address does not stop the others. Addresses keep their turn
 * until asked, and a status check or history that ended a scan goes after the rest in the next one.
 *
 * A node that gave no answer for a transaction is not asked for it again where it is met, other nodes are: unless
 * one of them has it, its order stays incomplete and it is asked for again. One such transaction is put to
 * every node again per scan, in turn, after everything else; while any hangs, scans report that failure and take its
 * timeout. A new instance finds them again, at the cost of one scan each.
 *
 * "Nothing older" from a node is believed only if its history reaches back to the slot read before, or else to an
 * hour before the oldest order was made (`getFirstAvailableBlock`, `getBlockTime`). A node that keeps less, or does
 * not answer these, lists what it has and leaves the order incomplete. With several nodes the node also has to know
 * the signature it lists on from. Public addresses are often balancers over several backends, which one address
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
 * One instance per store; concurrent calls to [scan] run one after another.
 */
public class Scanner internal constructor(
    private val rpc: RpcClient,
    private val store: ScanStore,
    private val pageSize: Int,
) {
    /** Works on the dispatcher of [rpc]. */
    public constructor(rpc: RpcClient, store: ScanStore) : this(rpc, store, DEFAULT_PAGE)

    private val mutex = Mutex()

    private val unanswered = Unanswered()

    private val silences = mutableMapOf<Address, Silence>()

    // Whatever ends a scan goes last, or first when only the steps before it left it too little of a quota.
    private var steps = Step.entries.toList()

    init {
        require(pageSize in 1..MAX_PAGE) { "Page size out of range: $pageSize" }
    }

    /**
     * Polls once. Pass every order that is not closed (see [close]), paid ones too, and the same ones to the reconciler.
     *
     * RPC trouble does not throw: it is reported in the result. Errors of [store] and [StoreClusterException] are
     * thrown.
     *
     * A scan can take long, mostly when the node is slow. What a complete order says is known as of the **start**
     * of this call at best: stamp freshness with the time read before calling, never after.
     * Waiting before the next call, including after a rate limit, is up to the caller.
     */
    public suspend fun scan(orders: List<PaymentOrder>): ScanReport =
        withContext(rpc.dispatcher) { mutex.withLock { scanLocked(orders) } }

    /**
     * What earlier scans stored, without asking any node: no order is complete, so the reconciler calls paid what is
     * covered and everything else unknown. For showing something before the first [scan].
     */
    public suspend fun stored(): ScanReport =
        withContext(rpc.dispatcher) {
            val stored = decode(store.read(), genesisHash)
            val arrived = stored.transfers.filter { it.confirmation != Confirmation.Dropped }
            ScanReport(arrived, emptySet(), stored.gone, closedOrders = stored.closedOrders())
        }

    /**
     * The application has taken note of these [ScanReport.disappeared] transfers: they are not reported again. Call
     * it after storing what follows from them, so that a crash in between only reports them twice.
     */
    public suspend fun acknowledge(disappeared: List<ObservedTransfer>): Unit =
        withContext(rpc.dispatcher) {
            mutex.withLock {
                // Only after the cluster of the store was checked.
                load()
                if (disappeared.isNotEmpty()) store.write(disappeared.associate { it.goneKey() to null })
            }
        }

    /**
     * Stops keeping what [orders] need, once nothing about them is left to settle: the closed ones are passed neither
     * to [scan] nor to the reconciler any more. [seen] is the reconciliation the application decided that on; its
     * transfers count as settled, and any other transfer under a closed reference shows as
     * [ReconciliationResult.closedPayments]. An order is refused, and nothing of it changes, as [CloseRefusal.Reason]
     * says. One nothing arrived for closes, expired or cancelled.
     *
     * Waits for a [scan] that is running. Stored transfers of a closed order are deleted: save first what a refund may
     * need, every property of the [io.github.antik21.arrivals.detect.ObservedTransfer] and the order itself. Vanished
     * payments stay reported until [acknowledge]. Close an order the scan reads completely when you can: a payment
     * not read yet may never be seen once no open order makes the scanner read the token account. To reopen an order,
     * pass it to [scan] again. A person done with a [ReconciliationResult.closedPayments] entry closes its order
     * again, with a result of [stored] that shows it.
     *
     * @throws IllegalArgumentException for an order that [seen] has no result of.
     */
    public suspend fun close(
        orders: List<PaymentOrder>,
        seen: ReconciliationResult,
    ): CloseResult = withContext(rpc.dispatcher) { mutex.withLock { closeLocked(orders, seen) } }

    private suspend fun closeLocked(
        orders: List<PaymentOrder>,
        seen: ReconciliationResult,
    ): CloseResult {
        val plan = planClose(orders, load(), seen, genesisHash)
        if (plan.references.isEmpty()) return plan.result
        store.write(plan.remember)
        store.write(plan.forget)
        plan.references.forEach { silences -= it }
        return plan.result
    }

    private val genesisHash: String get() = rpc.cluster.genesisHash

    private suspend fun scanLocked(orders: List<PaymentOrder>): ScanReport {
        val stored = load()
        val nodes = rpc.operation()
        try {
            nodes.verifyCluster()
        } catch (e: RpcException) {
            val arrived = stored.transfers.filter { it.confirmation != Confirmation.Dropped }
            return ScanReport(
                arrived,
                emptySet(),
                stored.gone,
                failures = listOf(e),
                closedOrders = stored.closedOrders(),
            )
        }
        return poll(nodes, orders.sortedByDescending { it.createdAt }, stored)
    }

    private suspend fun load(): Stored {
        val stored = decode(store.read(), genesisHash)
        if (stored.unreadable.isEmpty()) return stored
        // A position may lie past what an unreadable entry held. Positions go first, in their own write: a store
        // that stops half way must not keep one past a transfer it has lost.
        store.write(stored.histories.keys.associate { historyKey(it) to null })
        store.write(stored.unreadable.associateWith { null })
        return Stored(stored.transfers, emptyMap(), emptySet(), stored.closed, stored.gone)
    }

    private suspend fun poll(
        rpc: RpcClient,
        orders: List<PaymentOrder>,
        stored: Stored,
    ): ScanReport {
        val unsettled = stored.transfers.filter { it.confirmation != Confirmation.Finalized }
        val recipients = (orders.map { it.recipient } + unsettled.map { it.recipient }).toSet()
        val session = ScanSession(rpc, recipients, Ledger(store, stored, genesisHash), pageSize, unanswered, silences)
        val accounts = orders.map { deriveTokenAddress(it.recipient, it.token.mint) }.toSet()
        // Nothing of an order can have landed before it was made; the margin is for the two clocks.
        val oldest = LinkedHashMap<Address, Instant>()
        orders.forEach { oldest[it.reference] = it.createdAt - CLOCK_MARGIN }
        orders.forEach {
            val account = deriveTokenAddress(it.recipient, it.token.mint)
            oldest.merge(account, it.createdAt - CLOCK_MARGIN, ::minOf)
        }
        val complete = run(session, oldest)
        // Stored before this scan and not finalized: without its status nothing says it is still on the chain.
        val before = unsettled.map { it.signature.base58 }.toSet()
        val doubtful =
            session.ledger
                .unsettled()
                .filter { it.signature.base58 in before && it.signature.base58 !in session.checked }
                .flatMap { it.foundVia + it.accountKeys }
                .toSet()
        return ScanReport(
            transfers = session.ledger.transfers,
            completeOrderIds =
                orders.filter { it.reference in complete && it.reference !in doubtful }.map { it.id }.toSet(),
            disappeared = session.ledger.disappeared,
            strayScanComplete = complete.containsAll(accounts),
            failures = session.failures + rpc.foreignNodes,
            closedOrders = stored.closedOrders(),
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
        blocking?.let {
            val others = steps - it
            steps = if (it == steps.first() || session.silent) others + it else listOf(it) + others
        }
        return complete - session.unread
    }

    private suspend fun read(
        session: ScanSession,
        addresses: Map<Address, Instant>,
    ): Set<Address> {
        val pending = session.ledger.confirmed()
        val states = addresses.keys.associateWith { session.ledger.history(it) }
        var turn = states.values.maxOfOrNull { maxOf(it?.topTurn ?: 0, it?.belowTurn ?: 0) } ?: 0
        val reads =
            addresses.mapValues { (address, oldest) ->
                val pendingSlot = pending.filter { address in it.foundVia }.maxOfOrNull { it.slot } ?: 0
                AddressRead(session, address, states[address], { ++turn }, pendingSlot, oldest)
            }
        val queue = order(reads)
        // Everybody gets a share first; what is left then goes to the long histories.
        val share = session.share(queue.size)
        queue.forEach { key ->
            val read = reads.getValue(key.address)
            if (key.top) read.top(share) else read.below(share)
        }
        queue.map { it.address }.distinct().forEach { address ->
            val read = reads.getValue(address)
            if (read.cut && read.unfinished) read.below(MAX_TRANSACTIONS)
        }
        return reads.filterValues { it.complete }.keys
    }

    /**
     * Every top read goes before every read further down, so nothing old keeps new entries from being seen. Only a
     * read further down that was left waiting while every top had its turn goes first, or a tight quota would keep it
     * there for ever.
     */
    private fun order(reads: Map<Address, AddressRead>): List<ReadKey> {
        val tops = reads.entries.sortedBy { it.value.state.topTurn }
        val served =
            tops
                .firstOrNull()
                ?.value
                ?.state
                ?.topTurn ?: 0
        val (waiting, below) =
            reads.entries
                .filter { it.value.unfinished }
                .sortedBy { it.value.state.belowTurn }
                .partition { it.value.state.belowTurn < served }
        return waiting.take(1).map { ReadKey(it.key, top = false) } +
            tops.map { ReadKey(it.key, top = true) } +
            (waiting.drop(1) + below).map { ReadKey(it.key, top = false) }
    }

    private enum class Step { Statuses, Histories, Retry }

    private companion object {
        val CLOCK_MARGIN: Duration = Duration.ofHours(1)
        const val DEFAULT_PAGE = 100
        const val MAX_PAGE = 1000
    }
}
