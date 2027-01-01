package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val HISTORY = "getSignaturesForAddress"

/** Two nodes that disagree about what is final or how much history they keep. */
class ScannerSideReadTest {
    private val order = order()
    private val first = FakeNode()
    private val second = FakeNode()
    private val store = MemoryScanStore()
    private var slot = 0L

    private fun scanner(pageSize: Int = 100) =
        Scanner(RpcClient(Cluster.DEVNET, first, listOf(second)), store, pageSize)

    private fun add(signature: String) {
        val transaction =
            payment(signature, 1, listOf(order.reference), slot = ++slot, blockTime = START.epochSecond + slot)
        first.add(transaction)
        second.add(transaction)
    }

    private fun refuse(node: FakeNode) {
        node.intercept = { _, _ -> RpcHttpResponse(401, "") }
    }

    private fun ScanReport.status(): OrderStatus =
        Reconciler
            .reconcile(listOf(order), this, START)
            .orders
            .getValue(order.id)
            .status

    @Test
    fun `the floor never passes a payment that is only confirmed`() =
        runTest {
            val paid = payment("paid", 10_000_000, listOf(order.reference), slot = 10)
            val later = payment("later", 1, emptyList(), slot = 12)
            first.add(paid)
            first.add(later)
            // The same chain, a moment behind in finality.
            second.add(paid, final = false)
            second.add(later)
            // The first node names the finalized slot and then fails, so the second one gives the pages.
            first.intercept = { method, _ ->
                RpcHttpResponse(503, "").takeIf { method == HISTORY || method == "getTransaction" }
            }
            val scanner = scanner()
            scanner.scan(listOf(order))
            // Later only a node whose ledger begins past the payment answers.
            first.intercept = { _, _ -> null }
            first.drop("paid")
            first.firstBlock = 11
            first.firstBlockTime = START.epochSecond + 11
            refuse(second)

            repeat(3) { assertEquals(OrderStatus.Unknown, scanner.scan(listOf(order)).status(), "scan $it") }
        }

    @Test
    fun `a history short for one scan beside a position no node has is read again`() =
        runTest {
            add("old")
            val scanner = scanner()
            scanner.scan(listOf(order))
            (1..10).forEach { add("p$it") }
            refuse(second)
            first.drop("old")
            // For a while the node keeps only the newest, as when its long-term storage is away.
            first.firstBlock = 7
            first.firstBlockTime = START.epochSecond + 7
            scanner.scan(listOf(order))
            first.firstBlock = 0
            first.firstBlockTime = START.epochSecond - 86_400

            scanner.scan(listOf(order))
            val report = scanner.scan(listOf(order))

            assertEquals((1..10).map { "p$it" }.toSet() + "old", report.transfers.map { it.signature.name }.toSet())
            assertEquals(setOf(order.id), report.completeOrderIds)
        }

    @Test
    fun `an address that only errs does not take the one answer of a node every time`() =
        runTest {
            val other = order(id = "order-2", seed = 40)
            var served = 0
            first.add(payment("paid", 10_000_000, listOf(other.reference), slot = 10))
            // The node answers one history request a scan, and for the first address that answer is an error.
            first.intercept = { method, asked ->
                when {
                    method != HISTORY -> null
                    served++ > 0 -> RpcHttpResponse(503, "")
                    asked == order.reference.base58 -> FakeNode.rpcError(-32603, "broken")
                    else -> null
                }
            }
            val scanner = Scanner(first.client(), store, 100)

            val found =
                (1..6).any {
                    served = 0
                    scanner.scan(listOf(order, other)).transfers.isNotEmpty()
                }

            assertTrue(found)
        }
}
