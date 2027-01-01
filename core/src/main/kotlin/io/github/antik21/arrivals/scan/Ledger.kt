package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer

/** The stored transfers and positions as one scan changes them, and the changes not yet written. */
internal class Ledger(
    private val store: ScanStore,
    stored: Stored,
    private val genesisHash: String,
) {
    private val current = LinkedHashMap(stored.transfers.associateBy { it.storeKey() })
    private val positions = stored.histories.toMutableMap()
    private val changes = LinkedHashMap<String, String?>()

    // Kept in the store until acknowledged, so that no cancelled scan loses the news.
    private val gone = LinkedHashMap(stored.gone.associateBy { it.storeKey() })

    val disappeared: List<ObservedTransfer> get() = gone.values.toList()

    /** What counts as arrived. */
    val transfers: List<ObservedTransfer> get() = current.values.filter { it.confirmation != Confirmation.Dropped }

    fun confirmed(): List<ObservedTransfer> = current.values.filter { it.confirmation == Confirmation.Confirmed }

    fun unsettled(): List<ObservedTransfer> = current.values.filter { it.confirmation != Confirmation.Finalized }

    fun history(address: Address): HistoryState? = positions[address]

    /** [found] is everything [signature] delivered; only a finalized answer may take a stored transfer away. */
    fun record(
        signature: String,
        finalized: Boolean,
        found: List<ObservedTransfer>,
    ) {
        found.forEach(::upsert)
        if (!finalized) return
        val kept = found.map { it.storeKey() }.toSet()
        unsettled().filter { it.signature.base58 == signature && it.storeKey() !in kept }.forEach(::remove)
    }

    /** For good: the transaction failed or delivered something else. */
    fun remove(transfer: ObservedTransfer) {
        current.remove(transfer.storeKey())
        changes[transfer.storeKey()] = null
        if (transfer.confirmation == Confirmation.Confirmed) notice(transfer)
    }

    /** Stops counting it but keeps it, so it can return: the node that lost it may be the one that is wrong. */
    fun drop(transfer: ObservedTransfer) {
        if (transfer.confirmation != Confirmation.Confirmed) return
        put(transfer.copy(confirmation = Confirmation.Dropped))
        notice(transfer)
    }

    private fun notice(transfer: ObservedTransfer) {
        gone[transfer.storeKey()] = transfer
        changes[transfer.goneKey()] = encode(transfer, genesisHash)
    }

    suspend fun save(
        address: Address? = null,
        state: HistoryState? = null,
    ) {
        if (address != null && state != null) {
            positions[address] = state
            changes[historyKey(address)] = encode(state, genesisHash)
        }
        if (changes.isEmpty()) return
        store.write(changes.toMap())
        changes.clear()
    }

    private fun upsert(found: ObservedTransfer) {
        val old = current[found.storeKey()]
        val merged =
            when {
                old == null -> found
                old.confirmation == Confirmation.Finalized -> old.copy(foundVia = old.foundVia + found.foundVia)
                else -> found.copy(foundVia = old.foundVia + found.foundVia)
            }
        if (merged != old) put(merged)
    }

    private fun put(transfer: ObservedTransfer) {
        current[transfer.storeKey()] = transfer
        changes[transfer.storeKey()] = encode(transfer, genesisHash)
        if (transfer.confirmation == Confirmation.Dropped) return
        // Back again: the notice of its loss would now be wrong.
        if (gone.remove(transfer.storeKey()) != null) changes[transfer.goneKey()] = null
    }
}
