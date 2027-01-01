package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.ui.details.ReceiptLabels
import io.github.antik21.arrivals.sample.ui.details.TransferMark
import io.github.antik21.arrivals.sample.ui.details.receiptText
import io.github.antik21.arrivals.sample.ui.details.transferMark
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** One transaction brought SOL and USDC: they share the signature and the wallet, and nothing else. */
@RunWith(RobolectricTestRunner::class)
internal class TwoAssetsTest : DetailsFixture() {
    private val usdcPart = transfer()
    private val solPart = usdcPart.copy(asset = Asset.Sol, amount = TokenAmount(1_000u, 9))

    private val solFirst = listOf(solPart, usdcPart)
    private val usdcFirst = listOf(usdcPart, solPart)

    private fun OrderDetailsUi.usdcRow() = transfers.single { it.amount.symbol == "USDC" }

    private fun OrderDetailsUi.solRow() = transfers.single { it.amount.symbol == "SOL" }

    private suspend fun seed(parts: List<ObservedTransfer>) {
        harness.seed(observed = parts.first())
        harness.add(parts.last())
    }

    private fun refundOpens(parts: List<ObservedTransfer>) =
        runBlocking<Unit> {
            seed(parts)
            val model = harness.model()
            assertEquals(2, harness.page(model) { it.transfers.size == 2 }.transfers.size)

            model.startRefund(PAY1)
            assertEquals("10.00", harness.page(model) { it.refund != null }.refund?.amount, "$parts")
            model.sign()
            harness.page(model) { it.usdcRow().refundState is TransferRefundUi.InProgress }
            assertEquals(TransferRefundUi.Manual, harness.page(model).solRow().refundState)
            assertNull(harness.page(model).solRow().refunded)
            assertEquals(emptyList(), harness.page(model).unread)
        }

    @Test
    fun theUsdcRefundOpensWithSolFirst() = refundOpens(solFirst)

    @Test
    fun theUsdcRefundOpensWithUsdcFirst() = refundOpens(usdcFirst)

    private fun rowsStayApart(parts: List<ObservedTransfer>) =
        runBlocking<Unit> {
            seed(parts)
            harness.flow.send(order(), usdcPart, usdc(4_000_000u), null, harness.seen())
            harness.outcome = io.github.antik21.arrivals.rpc.TransactionOutcome.Landed
            harness.flow.resolve()
            val page = harness.page(harness.model()) { it.usdcRow().refunded != null }

            assertNull(page.solRow().refunded)
            val labels =
                ReceiptLabels(
                    "T",
                    "O",
                    "A",
                    "S",
                    "V",
                    "C",
                    "To",
                    "N",
                    "Tx",
                    "Back",
                    "Asked",
                    "Stated",
                    "Open",
                    "%s",
                    "D",
                )
            val lines = receiptText(page, labels).lines()
            val sol = lines.indexOfFirst { it.startsWith("Tx: ") && "SOL" in it }
            val usdc = lines.indexOfFirst { it.startsWith("Tx: ") && "USDC" in it }
            assertEquals("  Back: 4.00 USDC", lines[usdc + 1])
            assertEquals(false, lines[sol + 1].startsWith("  "), lines[sol + 1])
            assertEquals(1, lines.count { it.startsWith("  Back") })

            assertEquals(TransferMark.NeedsAction, transferMark(page.solRow(), page.issues))
            assertNull(transferMark(page.usdcRow().without(), page.issues))
        }

    @Test
    fun theReceiptAndTheMarksKeepTheRowsApartWithSolFirst() = rowsStayApart(solFirst)

    @Test
    fun theReceiptAndTheMarksKeepTheRowsApartWithUsdcFirst() = rowsStayApart(usdcFirst)

    // As a plain payment, so that only the order's issues can mark it.
    private fun TransferUi.without() = copy(refundState = TransferRefundUi.Available)
}
