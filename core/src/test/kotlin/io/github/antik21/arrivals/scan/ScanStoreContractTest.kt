package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.ObservedTransfer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith

class ScanStoreContractTest {
    private val store = MemoryScanStore()

    /** A store that changes every update before it reaches a correct one. */
    private fun broken(change: suspend (ScanUpdate) -> List<ScanUpdate>): ScanStore =
        object : ScanStore by store {
            override suspend fun apply(update: ScanUpdate) = change(update).forEach { store.apply(it) }
        }

    private suspend fun rejects(store: ScanStore) {
        assertFailsWith<IllegalStateException> { checkScanStore(store) }
    }

    private fun key(transfer: ObservedTransfer) = Triple(transfer.signature, transfer.recipient, transfer.asset)

    @Test
    fun `accepts a correct store`() = runTest { checkScanStore(store) }

    @Test
    fun `rejects a store that keeps the old row`() =
        runTest {
            rejects(
                broken { update ->
                    val known = store.transfers().map(::key).toSet()
                    listOf(update.copy(saved = update.saved.filter { key(it) !in known }))
                },
            )
        }

    @Test
    fun `rejects a key without the associated flag`() =
        runTest {
            fun loose(transfer: ObservedTransfer) =
                Triple(transfer.signature, transfer.recipient, (transfer.asset as? Asset.SplToken)?.mint)
            rejects(
                broken { update ->
                    val saved = update.saved.associateBy(::loose)
                    val collided = store.transfers().filter { loose(it) in saved }
                    listOf(update.copy(removed = update.removed + collided, saved = saved.values.toList()))
                },
            )
        }

    @Test
    fun `rejects a store that removes after saving`() =
        runTest {
            rejects(
                broken { update ->
                    listOf(update.copy(removed = emptyList()), update.copy(saved = emptyList()))
                },
            )
        }

    @Test
    fun `rejects a store that keeps a value where null was saved`() =
        runTest {
            rejects(
                broken { update ->
                    val histories =
                        update.histories.mapValues { (address: Address, new) ->
                            val old = store.history(address)
                            new.copy(cursor = new.cursor ?: old?.cursor, resume = new.resume ?: old?.resume)
                        }
                    listOf(update.copy(histories = histories))
                },
            )
        }

    @Test
    fun `rejects a store that drops a field`() =
        runTest {
            rejects(broken { update -> listOf(update.copy(saved = update.saved.map { it.copy(payer = null) })) })
        }

    @Test
    fun `rejects a store that never deletes SOL rows`() =
        runTest {
            rejects(
                broken { update -> listOf(update.copy(removed = update.removed.filter { it.asset != Asset.Sol })) },
            )
        }
}
