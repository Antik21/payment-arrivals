package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val HISTORY = "getSignaturesForAddress"

class ScannerSilenceTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val scanner = Scanner(node.client(), store, 3)

    // Read in this order the first time: newest order first, then the shared token account.
    private val orders: List<PaymentOrder> =
        (0L..3L).map { order(id = "o$it", seed = 40 + 40 * it.toInt()).copy(createdAt = START.minusSeconds(it)) }

    private val ids = orders.map { it.id }.toSet()

    private fun asked() = node.calls.filter { it.first == HISTORY }.map { it.second }

    /** No answer at all, as after a timeout. */
    private fun silence(where: (method: String, first: String) -> Boolean) {
        node.intercept = { method, first -> if (where(method, first)) throw IOException("timeout") else null }
    }

    @Test
    fun `asks nothing more after a request got no answer`() =
        runTest {
            silence { method, first -> method == HISTORY && first != orders[0].reference.base58 }

            val report = scanner.scan(orders)

            assertEquals(listOf(orders[0], orders[1]).map { it.reference.base58 }, asked())
            assertEquals(setOf("o0"), report.completeOrderIds)
            assertEquals(false, report.strayScanComplete)
            assertIs<RpcException.Unreachable>(report.failures.single())
        }

    @Test
    fun `an address that always hangs does not starve the others`() =
        runTest {
            val hanging = orders[1].reference
            silence { method, first -> method == HISTORY && first == hanging.base58 }

            val rounds = (1..4).map { scanner.scan(orders).completeOrderIds }

            assertEquals(setOf("o0"), rounds[0])
            // Once it is put first, to tell a hang from a node's share of requests running out; never again.
            assertEquals(emptySet(), rounds[1])
            rounds.drop(2).forEach { assertEquals(ids - "o1", it) }
            assertEquals(0, store.readUpTo(hanging))
        }

    @Test
    fun `an error the node answered about one address does not stop the others`() =
        runTest {
            node.intercept = { method, first ->
                RpcHttpResponse(503, "").takeIf { method == HISTORY && first == orders[1].reference.base58 }
            }

            val report = scanner.scan(orders)

            assertEquals(5, asked().size)
            assertEquals(ids - "o1", report.completeOrderIds)
        }

    @Test
    fun `keeps the pages already read and leaves unasked addresses alone`() =
        runTest {
            fixture.flood(8)
            var pages = 0
            silence { method, _ -> method == HISTORY && ++pages == 3 }
            val long = fixture.order

            scanner.scan(listOf(long))
            val untouched = store.histories[MERCHANT_ATA]
            val fetched = node.count("getTransaction")

            assertNull(untouched)
            assertEquals(6, fetched)
            node.intercept = { _, _ -> null }
            assertEquals(setOf(long.id), scanner.scan(listOf(long)).completeOrderIds)
            assertEquals(8, node.count("getTransaction"))
        }

    @Test
    fun `a status check that never answers lets the histories go first next time`() =
        runTest {
            // Older and final, so that the end of neither history rests on a status request (see ScannerForkTest).
            node.add(FakeTransaction("older", extraKeys = listOf(orders[0].reference, MERCHANT_ATA), slot = 1))
            node.add(payment("paid", 10_000_000, listOf(orders[0].reference)), final = false)
            scanner.scan(orders)
            silence { method, _ -> method == "getSignatureStatuses" }
            node.calls.clear()

            val first = scanner.scan(orders)
            val afterFirst = asked().size
            val second = scanner.scan(orders)
            val third = scanner.scan(orders)
            val fourth = scanner.scan(orders)

            assertEquals(0, afterFirst)
            assertEquals(emptySet(), first.completeOrderIds)
            // Everything was read, but o0's payment is not finalized and its status stays unknown.
            listOf(second, third, fourth).forEach { assertEquals(ids - "o0", it.completeOrderIds) }
            assertEquals(3, node.count("getSignatureStatuses") - 1)
        }

    @Test
    fun `a hanging status check and a hanging address do not shut each other out`() =
        runTest {
            node.add(payment("paid", 10_000_000, listOf(orders[0].reference)), final = false)
            scanner.scan(orders)
            silence { method, first ->
                method == "getSignatureStatuses" || (method == HISTORY && first == orders[1].reference.base58)
            }

            val complete = (1..6).flatMap { scanner.scan(orders).completeOrderIds }.toSet()

            assertEquals(ids - "o0" - "o1", complete)
            assertTrue(node.count("getSignatureStatuses") >= 3)
        }
}
