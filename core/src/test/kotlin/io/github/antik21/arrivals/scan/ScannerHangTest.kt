package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val TRANSACTION = "getTransaction"

/** Transactions whose request is never answered: each hides itself and nothing else. */
class ScannerHangTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val scanner = Scanner(node.client(), fixture.store, 3)
    private val order = fixture.order
    private val unanswered = mutableListOf<String>()

    private fun hang(vararg signatures: String) {
        node.intercept = { method, first ->
            if (method == TRANSACTION && first in signatures) {
                unanswered += first
                throw IOException("timeout")
            }
            null
        }
    }

    private fun pay(
        signature: String,
        slot: Long,
        final: Boolean = true,
    ) = node.add(payment(signature, 10_000_000, listOf(order.reference), slot = slot), final)

    private suspend fun scans(
        count: Int = 20,
        orders: List<PaymentOrder> = listOf(order),
    ): List<ScanReport> = (1..count).map { scanner.scan(orders) }

    private fun ScanReport.found() = transfers.map { it.signature.name }.toSet()

    private fun ScanReport.complete() = order.id in completeOrderIds

    @Test
    fun `an older payment behind a hanging transaction is found`() =
        runTest {
            pay("paid", 100)
            pay("hang", 300)
            hang("hang")

            val reports = scans()

            assertEquals(setOf("paid"), reports.last().found())
            assertTrue(reports.none { it.complete() })
        }

    @Test
    fun `a newer payment is found after an interrupted read with a hanging transaction`() =
        runTest {
            pay("hang", 100)
            pay("junk", 200)
            hang("hang")
            scans(2)
            pay("paid", 300)

            val last = scans().last()

            assertEquals(setOf("junk", "paid"), last.found())
            assertEquals(false, last.complete())
        }

    @Test
    fun `several hanging transactions hide only themselves, at page borders too`() =
        runTest {
            (1..9).forEach { pay("p$it", 100L + it) }
            // Newest first in pages of three: the first of a page, the last of one and two in a row.
            val hanging = arrayOf("p9", "p7", "p4", "p3")
            hang(*hanging)

            val last = scans().last()

            assertEquals((1..9).map { "p$it" }.toSet() - hanging.toSet(), last.found())
            assertEquals(false, last.complete())
        }

    @Test
    fun `one request goes unanswered per scan, and each hanging transaction is asked again in turn`() =
        runTest {
            (1..3).forEach { pay("p$it", 100L + it) }
            hang("p3", "p2")

            val perScan =
                (1..8).map {
                    unanswered.clear()
                    scanner.scan(listOf(order))
                    unanswered.toList()
                }

            assertTrue(perScan.all { it.size == 1 }, "$perScan")
            assertEquals(listOf("p3", "p2"), perScan.take(2).flatten())
            assertEquals(
                mapOf("p3" to 3, "p2" to 3),
                perScan
                    .drop(2)
                    .flatten()
                    .groupingBy { it }
                    .eachCount(),
            )
        }

    @Test
    fun `a transaction that answers at last is read and the order completes`() =
        runTest {
            pay("paid", 100)
            pay("late", 200)
            hang("late")
            scans(5)
            node.intercept = { _, _ -> null }

            val reports = scans(3)

            assertEquals(setOf("paid", "late"), reports.last().found())
            assertTrue(reports.last().complete())
            assertEquals(2, reports.last().transfers.size)
        }

    @Test
    fun `a transaction listed under two addresses is asked once a scan and hides both`() =
        runTest {
            val other = order(id = "other", seed = 40)
            node.add(payment("hang", 1, listOf(order.reference, other.reference)))
            hang("hang")
            scans(3, listOf(order, other))
            unanswered.clear()

            val report = scanner.scan(listOf(order, other))

            assertEquals(listOf("hang"), unanswered)
            assertEquals(emptySet(), report.completeOrderIds)
            assertEquals(false, report.strayScanComplete)
        }

    @Test
    fun `a remembered transaction that turns out failed or dropped no longer holds the order`() =
        runTest {
            pay("failing", 100, final = false)
            pay("dropping", 200, final = false)
            hang("failing", "dropping")
            scans(3)
            node.drop("failing")
            node.drop("dropping")
            node.add(payment("failing", 1, listOf(order.reference), slot = 100, failed = true))
            // What the node has lost it now answers about, if only to say so.
            node.intercept = { _, _ -> null }

            val reports = scans(3)

            assertEquals(emptySet(), reports.last().found())
            assertTrue(reports.last().complete())
            assertTrue(reports.last().failures.isEmpty())
        }

    @Test
    fun `a new scanner asks each hanging transaction once more and goes on`() =
        runTest {
            (1..4).forEach { pay("p$it", 100L + it) }
            hang("p4", "p3")
            scans(3)

            val restarted = Scanner(node.client(), fixture.store, 3)
            val last = (1..3).map { restarted.scan(listOf(order)) }.last()

            assertEquals(setOf("p1", "p2"), last.found())
        }

    @Test
    fun `a stored transfer whose second read hangs does not hold back the others`() =
        runTest {
            pay("hang", 100, final = false)
            pay("other", 200, final = false)
            scanner.scan(listOf(order))
            node.finalize("hang")
            node.finalize("other")
            // The histories have lost them, so only the status check can finalize them.
            node.intercept = { method, first ->
                if (method == TRANSACTION && first == "hang") throw IOException("timeout")
                FakeNode.answer(JsonArray(emptyList())).takeIf { method == "getSignaturesForAddress" }
            }

            val last = scans().last()

            val confirmations = last.transfers.associate { it.signature.name to it.confirmation }
            assertEquals(Confirmation.Confirmed, confirmations["hang"])
            assertEquals(Confirmation.Finalized, confirmations["other"])
            assertEquals(false, last.complete())
        }

    @Test
    fun `an address that always hangs does not keep a remembered transaction from being asked again`() =
        runTest {
            val other = order(id = "other", seed = 40)
            pay("late", 100)
            hang("late")
            scans(1)
            node.intercept = { method, first ->
                if (first == other.reference.base58) throw IOException("timeout")
                null
            }

            val reports = scans(6, listOf(order, other))

            assertEquals(setOf("late"), reports.last().found())
            assertTrue(reports.last().complete())
        }

    @Test
    fun `cancelling a repeated question keeps the transaction remembered`() =
        runTest {
            pay("late", 100)
            hang("late")
            scans(1)
            node.intercept = { method, _ -> if (method == TRANSACTION) throw CancellationException() else null }
            assertFailsWith<CancellationException> { scanner.scan(listOf(order)) }
            node.intercept = { _, _ -> null }

            val reports = scans(2)

            assertEquals(setOf("late"), reports.last().found())
            assertTrue(reports.last().complete())
        }

    @Test
    fun `a transaction listed as failed is not asked again`() =
        runTest {
            pay("failing", 100, final = false)
            hang("failing")
            scans(1)
            node.drop("failing")
            node.add(payment("failing", 1, listOf(order.reference), slot = 100, failed = true))
            // The histories go before the repeated question in this scan.
            scanner.scan(listOf(order))
            unanswered.clear()

            scans(3)

            assertEquals(emptyList(), unanswered)
        }
}
