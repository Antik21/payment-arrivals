package io.github.antik21.arrivals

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
import kotlin.test.assertTrue

class UsageExampleTest {
    @Test
    fun `the example collects a payment and refunds it`() =
        runTest {
            val node = FakeNode()
            var saved: PaymentOrder? = null
            var polls = 0
            val shown = mutableListOf<String>()
            val (order, uri) = createRequest(MERCHANT.base58) { saved = it }
            val request = TransferRequest.parse(uri)

            node.intercept = { method, _ ->
                FakeNode.rpcError(429, "Too many requests").takeIf { polls == 0 && method != "getGenesisHash" }
            }
            val outcome =
                watchForPayment(
                    scanner = Scanner(node.client(), MemoryScanStore()),
                    order = order,
                    show = { shown += describe(it.status) },
                    pause = {
                        assertTrue(++polls < 5, "the payment never became final")
                        if (polls == 2) node.add(payment("paid", 4_500_000, request.references), final = false)
                        if (polls == 3) node.finalize("paid")
                    },
                )
            val refund = buildRefund(node.client(), order, outcome.transfers.single(), usdc("0"))

            assertEquals(order, saved)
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
    fun `a node that lost that history does not allow a second refund`() =
        runTest {
            val node = FakeNode()
            val refund =
                RefundTransaction(byteArrayOf(), PAYER, usdc("10"), false, FakeNode.LAST_VALID_HEIGHT)
            node.add(FakeTransaction("much-later", slot = 5_000_000))
            node.blockHeight = refund.lastValidBlockHeight + 4_000_000

            assertEquals(false, refundMayBeRebuilt(node.client(), refund, "landed-long-ago"))
        }
}
