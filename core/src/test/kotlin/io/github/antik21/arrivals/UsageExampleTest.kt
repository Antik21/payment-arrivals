package io.github.antik21.arrivals

import io.github.antik21.arrivals.request.TransferRequest
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UsageExampleTest {
    @Test
    fun `the example collects a payment and refunds it`() =
        runTest {
            val node = FakeNode()
            var shown: TransferRequest? = null
            var polls = 0
            val (order, transfers) =
                receivePayment(
                    rpc = node.client(),
                    store = MemoryScanStore(),
                    merchantWallet = MERCHANT.base58,
                    showRequest = { shown = TransferRequest.parse(it) },
                    awaitNextPoll = {
                        assertTrue(++polls < 5, "the payment never became final")
                        if (node.count("getTransaction") == 0) {
                            node.add(payment("paid", 4_500_000, shown!!.references), final = false)
                        } else {
                            node.finalize("paid")
                        }
                    },
                )
            val refund = refundInFull(node.client(), order, transfers.single(), usdc("0"))

            assertEquals("4.5", shown!!.amount)
            assertEquals(PAYER, refund.destinationOwner)
            assertContentEquals(byteArrayOf(1), refund.transaction.copyOfRange(0, 1))
        }
}
