package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsageExampleTest {
    @Test
    fun `the example collects a payment and refunds it`() =
        runTest {
            val node = FakeNode()
            var kept: PaymentOrder? = null
            val saved = mutableListOf<ObservedTransfer>()
            var polls = 0
            val shown = mutableListOf<String>()
            val (order, uri) = createRequest(MERCHANT.base58) { kept = it }
            val request = TransferRequest.parse(uri)

            node.intercept = { method, _ ->
                FakeNode.rpcError(429, "Too many requests").takeIf { polls == 0 && method != "getGenesisHash" }
            }
            val scanner = Scanner(node.client(), MemoryScanStore())
            val outcome =
                watchForPayment(
                    scanner = scanner,
                    order = order,
                    show = { shown += describe(it.status) },
                    recordVanished = { error("nothing vanished") },
                    askPerson = { _, _ -> error("nothing to settle") },
                    saveForRefunds = { saved += it },
                    pause = {
                        assertTrue(++polls < 5, "the payment never became final")
                        if (polls == 2) node.add(payment("paid", 4_500_000, request.references), final = false)
                        if (polls == 3) node.finalize("paid")
                    },
                )
            val refund = buildRefund(node.client(), order, outcome.transfers.single(), usdc("0"))

            assertEquals(order, kept)
            assertEquals(listOf(order.reference), scanner.stored().closedOrders.map { it.reference })
            assertEquals(outcome.transfers, saved)
            assertNull(buildRefund(node.client(), order, outcome.transfers.single(), usdc("4.5")))
            assertEquals("4.5", request.amount)
            assertEquals(describe(OrderStatus.Unknown), shown.first())
            assertEquals("Paid", shown.last())
            assertEquals(PAYER, assertNotNull(refund).destinationOwner)
            assertContentEquals(byteArrayOf(1), refund.transaction.copyOfRange(0, 1))
            assertIs<RefundSearch.NothingSeen>(
                findSentRefund(node.client(), order, outcome.transfers.single(), PAYER, refund.amount, emptySet()),
            )
        }

    @Test
    fun `the example keeps watching an order that close refused`() =
        runTest {
            val node = FakeNode()
            val scanner = Scanner(node.client(), MemoryScanStore())
            val order = order()
            var attempts = 0
            node.add(payment("paid", 10_000_000))

            val outcome =
                watchForPayment(
                    scanner = scanner,
                    order = order,
                    show = {},
                    recordVanished = {},
                    askPerson = { _, _ -> },
                    // A second payment is stored while the first is being saved, by another scan.
                    saveForRefunds = {
                        if (++attempts == 1) {
                            node.add(payment("twice", 10_000_000, slot = 101))
                            scanner.scan(listOf(order))
                        }
                    },
                    pause = {},
                )

            assertEquals(2, outcome.transfers.size)
            assertEquals(emptyList(), scanner.stored().closedOrders.toList())
        }

    @Test
    fun `a node that lost that history does not allow a second refund`() =
        runTest {
            val node = FakeNode()
            val refund =
                RefundTransaction(byteArrayOf(), PAYER, usdc("10"), false, FakeNode.LAST_VALID_HEIGHT)
            node.add(FakeTransaction("much-later", slot = 5_000_000))
            node.blockHeight = refund.lastValidBlockHeight + 4_000_000

            assertEquals(false, refundMayBeRebuilt(node.client(), sig("landed-long-ago"), refund.lastValidBlockHeight))
        }
}
