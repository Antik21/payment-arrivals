package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** Something old that cannot be read, or confirmed, never keeps what is new from being seen. */
class ScannerDiscoveryTest {
    private val fixture = ScanFixture()
    private val node = fixture.node

    // One scanner throughout: what it remembers between scans is part of what must not get in the way.
    private val scanner = Scanner(node.client(), fixture.store, 100)

    private suspend fun scan() = scanner.scan(listOf(order()))

    private fun pay(
        name: String,
        slot: Long,
        units: Long = 1,
    ) = node.add(payment(name, units, slot = slot, blockTime = START.epochSecond + slot))

    /** The node's history begins after the order was made, so it can never say that nothing older exists. */
    private fun shortHistory() {
        pay("oldest", 100)
        pay("mid", 101)
        node.firstBlock = 100
        node.firstBlockTime = START.epochSecond + 100
    }

    private fun ScanReport.found() = transfers.map { it.signature.name }.toSet()

    @Test
    fun `an entry that failed for a while in a short history hides no new payment and is read later`() =
        runTest {
            shortHistory()
            var failed = 0
            node.intercept = { method, first ->
                RpcHttpResponse(503, "").takeIf { method == "getTransaction" && first == "oldest" && failed++ < 4 }
            }
            repeat(3) { scan() }
            pay("paid", 200, units = 10_000_000)

            val report = scan()

            assertContains(report.found(), "paid")
            repeat(3) { scan() }
            assertEquals(setOf("oldest", "mid", "paid"), scan().found())
        }

    @Test
    fun `an entry that can never be read hides no new payment and keeps the order unknown`() =
        runTest {
            pay("unreadable", 100)
            node.intercept = { method, first ->
                FakeNode.rpcError(-32603, "broken").takeIf { method == "getTransaction" && first == "unreadable" }
            }
            repeat(3) { scan() }
            assertEquals(OrderStatus.Unknown, fixture.status(scan()))

            pay("paid", 200, units = 10_000_000)
            val report = scan()

            assertEquals(setOf("paid"), report.found())
            assertEquals(emptySet(), report.completeOrderIds)
        }

    @Test
    fun `one that can be read at last completes the order`() =
        runTest {
            val unpaid = order()
            pay("late", 100)
            node.intercept = { method, first ->
                FakeNode.rpcError(-32603, "broken").takeIf { method == "getTransaction" && first == "late" }
            }
            repeat(3) { scan() }
            node.intercept = { _, _ -> null }

            val report = scan()

            assertEquals(setOf(unpaid.id), report.completeOrderIds)
            val result = Reconciler.reconcile(listOf(unpaid), report, START)
            assertEquals(
                1uL,
                (result.orders.getValue(unpaid.id).status as OrderStatus.PartiallyPaid).received.baseUnits,
            )
        }

    @Test
    fun `an entry that one view of the chain holds as not final and cannot serve is not passed for good`() =
        runTest {
            val scanner = Scanner(node.client(), fixture.store, 2)
            pay("p1", 1)
            node.add(payment("p2", 1, slot = 2, blockTime = START.epochSecond + 2), final = false)
            pay("p3", 3)
            pay("p4", 4)
            // Only the newest page of each history: everything below is left for later.
            node.lagging = { _, options -> "before" in options }
            scanner.scan(listOf(order()))
            node.lagging = { _, _ -> false }
            node.intercept = { method, first ->
                FakeNode.rpcError(-32603, "gone").takeIf { method == "getTransaction" && first == "p2" }
            }
            scanner.scan(listOf(order()))
            node.intercept = { _, _ -> null }
            node.finalize("p2")

            val report = scanner.scan(listOf(order()))

            assertEquals(setOf("p1", "p2", "p3", "p4"), report.found())
        }
}
