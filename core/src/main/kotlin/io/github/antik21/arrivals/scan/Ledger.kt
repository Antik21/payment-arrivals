package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer

private fun ObservedTransfer.key(): Triple<String, Address, Asset> = Triple(signature, recipient, asset)

/** The stored transfers as one scan changes them, and the changes not yet written. */
internal class Ledger(
    private val store: ScanStore,
    stored: List<ObservedTransfer>,
) {
    private val current = LinkedHashMap(stored.associateBy { it.key() })
    private val saved = LinkedHashMap<Triple<String, Address, Asset>, ObservedTransfer>()
    private val removed = mutableListOf<ObservedTransfer>()
    val disappeared = mutableListOf<ObservedTransfer>()

    /** What counts as arrived. */
    val transfers: List<ObservedTransfer> get() = current.values.filter { it.confirmation != Confirmation.Dropped }

    fun confirmed(): List<ObservedTransfer> = current.values.filter { it.confirmation == Confirmation.Confirmed }

    fun unsettled(): List<ObservedTransfer> = current.values.filter { it.confirmation != Confirmation.Finalized }

    /** [found] is everything [signature] delivered; only a finalized answer may take a stored transfer away. */
    fun record(
        signature: String,
        finalized: Boolean,
        found: List<ObservedTransfer>,
    ) {
        found.forEach(::upsert)
        if (!finalized) return
        val kept = found.map { it.key() }.toSet()
        unsettled().filter { it.signature == signature && it.key() !in kept }.forEach(::remove)
    }

    /** For good: the transaction failed or delivered something else. */
    fun remove(transfer: ObservedTransfer) {
        current.remove(transfer.key())
        saved.remove(transfer.key())
        removed += transfer
        if (transfer.confirmation == Confirmation.Confirmed) disappeared += transfer
    }

    /** Stops counting it but keeps it, so it can return: the node that lost it may be the one that is wrong. */
    fun drop(transfer: ObservedTransfer) {
        if (transfer.confirmation != Confirmation.Confirmed) return
        val dropped = transfer.copy(confirmation = Confirmation.Dropped)
        current[transfer.key()] = dropped
        saved[transfer.key()] = dropped
        disappeared += transfer
    }

    suspend fun save(
        address: Address? = null,
        state: HistoryState? = null,
    ) {
        val histories = if (address != null && state != null) mapOf(address to state) else emptyMap()
        if (saved.isEmpty() && removed.isEmpty() && histories.isEmpty()) return
        store.apply(ScanUpdate(saved.values.toList(), removed.toList(), histories))
        saved.clear()
        removed.clear()
    }

    private fun upsert(found: ObservedTransfer) {
        val key = found.key()
        val old = current[key]
        val merged =
            when {
                old == null -> found
                old.confirmation == Confirmation.Finalized -> old.copy(foundVia = old.foundVia + found.foundVia)
                else -> found.copy(foundVia = old.foundVia + found.foundVia)
            }
        if (merged == old) return
        current[key] = merged
        saved[key] = merged
    }
}
