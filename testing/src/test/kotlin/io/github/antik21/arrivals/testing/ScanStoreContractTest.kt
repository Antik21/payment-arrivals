package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.scan.ScanStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

private class MapStore(
    val entries: MutableMap<String, String> = mutableMapOf(),
) : ScanStore {
    override suspend fun read(): Map<String, String> = entries.toMap()

    override suspend fun write(changes: Map<String, String?>) {
        changes.forEach { (key, value) -> if (value == null) entries -= key else entries[key] = value }
    }
}

class ScanStoreContractTest {
    private val store = MapStore()

    /** A store that changes every write before it reaches a correct one. */
    private fun broken(change: suspend (Map<String, String?>) -> Map<String, String?>): ScanStore =
        object : ScanStore by store {
            override suspend fun write(changes: Map<String, String?>) = store.write(change(changes))
        }

    private suspend fun rejects(
        rule: String,
        store: ScanStore,
    ) {
        val failure = assertFailsWith<IllegalStateException> { checkScanStore(store) }
        assertContains(failure.message.orEmpty(), rule)
    }

    @Test
    fun `accepts a correct store`() = runTest { checkScanStore(store) }

    @Test
    fun `rejects a store that keeps the old value`() =
        runTest {
            rejects("replaces", broken { changes -> changes.filter { it.value == null || it.key !in store.entries } })
        }

    @Test
    fun `rejects a store that ignores deletions`() =
        runTest { rejects("deletes", broken { changes -> changes.filterValues { it != null } }) }

    @Test
    fun `rejects a store that folds the case of keys`() =
        runTest { rejects("exactly", broken { changes -> changes.mapKeys { it.key.lowercase() } }) }

    @Test
    fun `rejects a store that trims keys`() =
        runTest { rejects("exactly", broken { changes -> changes.mapKeys { it.key.trim() } }) }

    @Test
    fun `rejects a store that cuts long values`() =
        runTest { rejects("long value", broken { changes -> changes.mapValues { it.value?.take(1_000) } }) }

    @Test
    fun `rejects a store that takes only part of a large call`() =
        runTest {
            rejects("large call", broken { changes -> changes.entries.take(999).associate { it.toPair() } })
        }

    @Test
    fun `rejects a store that returns its live map`() =
        runTest {
            val live =
                object : ScanStore by store {
                    override suspend fun read(): Map<String, String> = store.entries
                }

            rejects("snapshot", live)
        }

    @Test
    fun `accepts a store that keeps its data for a new instance`() =
        runTest { checkScanStore { MapStore(store.entries) } }

    @Test
    fun `rejects a store that forgets everything at a restart`() =
        runTest {
            val failure = assertFailsWith<IllegalStateException> { checkScanStore { MapStore() } }

            assertContains(failure.message.orEmpty(), "restart")
        }

    @Test
    fun `refuses a store with entries`() =
        runTest {
            store.entries["a"] = "1"

            rejects("empty store", store)
        }
}
