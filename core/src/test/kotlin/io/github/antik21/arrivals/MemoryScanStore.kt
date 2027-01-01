package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.HistoryState
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.decode
import io.github.antik21.arrivals.scan.historyKey

private val GENESIS = Regex("\"genesis\":\"([^\"]+)\"")

/** Keeps everything in memory; an application stores the same strings in a database, in one transaction per write. */
internal class MemoryScanStore : ScanStore {
    val entries = LinkedHashMap<String, String>()

    val histories: Map<Address, HistoryState> get() = decoded().histories

    fun transfers(): List<ObservedTransfer> = decoded().transfers

    /** The newest entry the next read stops at. */
    fun cursor(address: Address): String? =
        histories[address]
            ?.done
            ?.newest
            ?.signature
            ?.let(::nameOf)

    /** The slot up to which the history was read. */
    fun readUpTo(address: Address): Long = histories[address]?.done?.slot ?: 0

    // Whatever cluster wrote it: a local network has a genesis of its own.
    private fun decoded() =
        decode(
            entries,
            entries.values.firstOrNull()?.let { GENESIS.find(it)?.groupValues?.get(1) } ?: Cluster.DEVNET.genesisHash,
        )

    override suspend fun read(): Map<String, String> = entries.toMap()

    override suspend fun write(changes: Map<String, String?>) {
        changes.forEach { (key, value) -> if (value == null) entries -= key else entries[key] = value }
    }
}
