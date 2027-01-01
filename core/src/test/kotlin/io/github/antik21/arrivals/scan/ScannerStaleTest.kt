package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/** A stored transfer that is not finalized vouches for nothing unless this scan learned its status. */
class ScannerStaleTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val scanner = Scanner(node.client(), fixture.store, 3)
    private val order = fixture.order

    private suspend fun scan() = scanner.scan(listOf(order))

    private fun pay(
        signature: String,
        final: Boolean,
    ) = node.add(payment(signature, 10_000_000, listOf(order.reference)), final)

    /** Every scan after the payment is gone, with [method] answered by [fault]. */
    private fun forkedAway(
        method: String,
        fault: () -> RpcHttpResponse,
    ) = runTest {
        pay("paid", final = false)
        scan()
        node.drop("paid")
        node.intercept = { asked, _ -> if (asked == method) fault() else null }

        repeat(4) { assertEquals(emptySet(), scan().completeOrderIds, "scan ${it + 2}") }
    }

    @Test
    fun `rate limited status check`() = forkedAway("getSignatureStatuses") { rateLimited(1) }

    @Test
    fun `status check answered with an error`() = forkedAway("getSignatureStatuses") { RpcHttpResponse(503, "") }

    @Test
    fun `status check nobody answers`() = forkedAway("getSignatureStatuses") { throw IOException("timeout") }

    @Test
    fun `finalized slot not told`() = forkedAway("getEpochInfo") { RpcHttpResponse(503, "") }

    @Test
    fun `status answered by a node that is behind`() =
        runTest {
            pay("paid", final = false)
            scan()
            node.drop("paid")
            node.lagging = { method, _ -> method == "getSignatureStatuses" }

            assertEquals(emptySet(), scan().completeOrderIds)
        }

    @Test
    fun `a later batch of statuses not reached`() =
        runTest {
            repeat(257) { pay("p$it", final = false) }
            scan()
            var batches = 0
            node.intercept = { method, _ ->
                RpcHttpResponse(503, "").takeIf { method == "getSignatureStatuses" && ++batches % 2 == 0 }
            }

            assertEquals(emptySet(), scan().completeOrderIds)
        }

    @Test
    fun `a finalized payment does not flicker`() =
        runTest {
            pay("paid", final = true)
            pay("extra", final = false)
            scan()
            node.intercept = { method, _ ->
                RpcHttpResponse(503, "").takeIf { method == "getSignatureStatuses" }
            }

            val report = scan()

            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(OrderStatus.Paid(Confirmation.Finalized), fixture.status(report))
        }

    @Test
    fun `a payment read for the first time needs no second status`() =
        runTest {
            pay("paid", final = false)

            assertEquals(setOf(order.id), scan().completeOrderIds)
        }

    @Test
    fun `a status learned completes the order, finalized or not`() =
        runTest {
            pay("paid", final = false)
            scan()
            // Without the histories, so that the status alone says it.
            node.intercept = { method, _ ->
                FakeNode.answer(JsonArray(emptyList())).takeIf { method == "getSignaturesForAddress" }
            }

            assertEquals(setOf(order.id), scan().completeOrderIds)
        }
}
