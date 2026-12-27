package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reads what arrived for the given orders and keeps it in [store].
 *
 * Histories are read least recently read first, and the order survives restarts with the store. A long history is
 * read page by page of [pageSize] and resumed where a rate limit or cancellation stopped it; its order stays
 * incomplete until the read has closed the gap. Cursors move only over finalized, examined signatures.
 *
 * A transfer that is not finalized is judged by its own signature, never by its absence from a history. One that a
 * node finalized past its slot does not know stops counting and is asked about again by every scan. A node with holes
 * in its ledger can still hide a payment never seen before: the library cannot tell that from a complete history.
 * One instance per store; concurrent calls to [scan] run one after another. Call it from a background dispatcher.
 */
public class Scanner(
    private val rpc: RpcClient,
    private val store: ScanStore,
    private val pageSize: Int = DEFAULT_PAGE,
) {
    private val mutex = Mutex()

    init {
        require(pageSize in 1..MAX_PAGE) { "Page size out of range: $pageSize" }
    }

    /**
     * Polls once. Pass every order that can still change or be matched by hand, not only the unpaid ones.
     *
     * RPC trouble does not throw: it is reported in the result. Errors of [store] are thrown.
     * Waiting before the next call, including after a rate limit, is up to the caller.
     */
    public suspend fun scan(orders: List<PaymentOrder>): ScanReport =
        mutex.withLock {
            val stored = store.transfers()
            val arrived = stored.filter { it.confirmation != Confirmation.Dropped }
            try {
                rpc.verifyCluster()
            } catch (e: RpcException) {
                return@withLock ScanReport(arrived, orders.map { it.id }.toSet(), emptyList(), false, listOf(e))
            }
            poll(orders.sortedByDescending { it.createdAt }, stored)
        }

    private suspend fun poll(
        orders: List<PaymentOrder>,
        stored: List<ObservedTransfer>,
    ): ScanReport {
        val unsettled = stored.filter { it.confirmation != Confirmation.Finalized }
        val recipients = (orders.map { it.recipient } + unsettled.map { it.recipient }).toSet()
        val session = ScanSession(rpc, recipients, Ledger(store, stored), pageSize)
        session.checkUnsettled()
        val pending = session.ledger.confirmed()
        val accounts = orders.map { associatedTokenAddress(it.recipient, it.token.mint) }.toSet()
        val complete = read(session, orders.map { it.reference } + accounts, pending)
        return ScanReport(
            transfers = session.ledger.transfers,
            incompleteOrders = orders.filter { it.reference !in complete }.map { it.id }.toSet(),
            disappeared = session.ledger.disappeared,
            strayScanComplete = complete.containsAll(accounts),
            failures = session.failures,
        )
    }

    private suspend fun read(
        session: ScanSession,
        addresses: List<Address>,
        pending: List<ObservedTransfer>,
    ): Set<Address> {
        val states = addresses.distinct().associateWith { store.history(it) }
        var turn = states.values.maxOfOrNull { it?.readOrder ?: 0 } ?: 0
        val complete = mutableSetOf<Address>()
        for ((address, state) in states.entries.sortedBy { it.value?.readOrder ?: 0 }) {
            val pendingSlot = pending.filter { address in it.foundVia }.maxOfOrNull { it.slot } ?: 0
            if (HistoryRead(session, address, state, ++turn, pendingSlot).run()) complete += address
        }
        return complete
    }

    private companion object {
        const val DEFAULT_PAGE = 100
        const val MAX_PAGE = 1000
    }
}
