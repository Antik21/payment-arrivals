package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val PAID = OrderStatus.Paid(Confirmation.Finalized)

/** What the scanner does with what the application kept for it. */
class ScannerStoreTest {
    private val fixture = ScanFixture()
    private val node: FakeNode = fixture.node
    private val store = fixture.store
    private val order = fixture.order

    private suspend fun paidAndStored() {
        node.add(payment("real", 10_000_000))
        assertEquals(PAID, fixture.status(fixture.scan()))
        assertTrue(store.readUpTo(order.reference) > 0)
    }

    private fun transferKey() = store.entries.keys.single { it.startsWith("transfer:") }

    private fun historyKeys() = store.entries.keys.filter { it.startsWith("history:") }

    @Test
    fun `a transfer is read again when its entry is corrupt or of another version`() =
        runTest {
            paidAndStored()
            val good = store.entries.getValue(transferKey())
            val broken =
                mapOf(
                    "truncated" to good.take(good.length / 2),
                    "newer" to good.replace("\"v\":1", "\"v\":2"),
                    "not json" to "\u0000",
                    "not an object" to "[]",
                    "bad amount" to good.replace("\"amount\":\"10000000\"", "\"amount\":\"-1\""),
                    "unknown state" to good.replace("\"Finalized\"", "\"Rooted\""),
                    "of another key" to good.replace("\"real\"", "\"other\""),
                )

            broken.forEach { (what, value) ->
                store.entries[transferKey()] = value

                val report = fixture.scan()

                assertEquals(PAID, fixture.status(report), what)
                assertEquals(good, store.entries.getValue(transferKey()), what)
            }
        }

    @Test
    fun `until it is read again the order is unknown, not unpaid`() =
        runTest {
            paidAndStored()
            store.entries[transferKey()] = "gone bad"
            node.intercept = { method, _ -> rateLimited(1).takeIf { method == "getSignaturesForAddress" } }

            val report = fixture.scan()

            assertEquals(OrderStatus.Unknown, fixture.status(report))
            // One write: a crash from here on must not find a position past a transfer that is no longer stored.
            assertEquals(0, store.readUpTo(order.reference))
            node.intercept = { _, _ -> null }
            assertEquals(PAID, fixture.status(fixture.scan()))
        }

    @Test
    fun `positions are dropped before the entry that cannot be read`() =
        runTest {
            paidAndStored()
            val bad = transferKey()
            store.entries[bad] = "gone bad"
            val writes = mutableListOf<Map<String, String?>>()
            val recording =
                object : ScanStore by store {
                    override suspend fun write(changes: Map<String, String?>) {
                        writes += changes
                        store.write(changes)
                    }
                }
            val positions = historyKeys()

            Scanner(node.client(), recording, 3).scan(listOf(order))

            assertEquals(listOf(positions.toSet(), setOf(bad)), writes.take(2).map { it.keys })
            assertTrue(writes.take(2).flatMap { it.values }.all { it == null })
        }

    @Test
    fun `a store that writes only half of a change cannot keep a position past a lost transfer`() =
        runTest {
            paidAndStored()
            store.entries[transferKey()] = "gone bad"
            // Applies the first entry of a write and dies, like a database written without a transaction.
            val half =
                object : ScanStore {
                    override suspend fun read() = store.read()

                    override suspend fun write(changes: Map<String, String?>) {
                        store.write(changes.entries.take(1).associate { it.key to it.value })
                        error("disk full")
                    }
                }

            repeat(3) { runCatching { Scanner(node.client(), half, 3).scan(listOf(order)) } }

            assertEquals(PAID, fixture.status(fixture.scan()))
        }

    @Test
    fun `an unreadable position or an unknown key only costs reading again`() =
        runTest {
            paidAndStored()
            listOf(historyKeys().first(), "transfer-v9:real").forEach { key ->
                store.entries[key] = """{"v":9}"""

                assertEquals(PAID, fixture.status(fixture.scan()), key)
                assertTrue(store.readUpTo(order.reference) > 0, key)
            }
            assertTrue("transfer-v9:real" !in store.entries)
        }

    @Test
    fun `stored transfers are read without a node and prove payment only`() =
        runTest {
            val unpaid = order(id = "order-2", seed = 40)
            paidAndStored()
            val requests = node.calls.size

            val report = Scanner(node.client(), store).stored()

            val result = Reconciler.reconcile(listOf(order, unpaid), report, START)
            assertEquals(PAID, result.orders.getValue(order.id).status)
            assertEquals(OrderStatus.Unknown, result.orders.getValue(unpaid.id).status)
            assertEquals(requests, node.calls.size)
            assertEquals(emptySet(), report.completeOrderIds)
        }

    @Test
    fun `reading what is stored changes nothing`() =
        runTest {
            paidAndStored()
            store.entries["transfer:bad"] = "x"
            val before = store.entries.toMap()

            val report = Scanner(node.client(), store).stored()

            assertEquals(1, report.transfers.size)
            assertEquals(before, store.entries)
        }

    @Test
    fun `an order the scan was not given is never unpaid`() =
        runTest {
            val forgotten = order(id = "order-2", seed = 40)

            val result = Reconciler.reconcile(listOf(order, forgotten), fixture.scan(), START)

            assertEquals(OrderStatus.AwaitingPayment, result.orders.getValue(order.id).status)
            assertEquals(OrderStatus.Unknown, result.orders.getValue(forgotten.id).status)
        }
}
