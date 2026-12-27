package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.HistoryState
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.ScanUpdate

/** Keeps everything in memory; an application stores the same data in a database, in one transaction per update. */
internal class MemoryScanStore : ScanStore {
    val histories = mutableMapOf<Address, HistoryState>()
    private val saved = LinkedHashMap<Any, ObservedTransfer>()

    fun cursor(address: Address): String? = histories[address]?.cursor

    override suspend fun history(address: Address): HistoryState? = histories[address]

    override suspend fun transfers(): List<ObservedTransfer> = saved.values.toList()

    override suspend fun apply(update: ScanUpdate) {
        update.removed.forEach { saved.remove(Triple(it.signature, it.recipient, it.asset)) }
        update.saved.forEach { saved[Triple(it.signature, it.recipient, it.asset)] = it }
        histories.putAll(update.histories)
    }
}
