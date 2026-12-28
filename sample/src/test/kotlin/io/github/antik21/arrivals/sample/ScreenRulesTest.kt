package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.ui.details.TransferMark
import io.github.antik21.arrivals.sample.ui.details.isResolved
import io.github.antik21.arrivals.sample.ui.details.transferMark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScreenRulesTest {
    private val partly = OrderStatusUi.PartiallyPaid("10.00 USDC", "2.50 USDC")

    @Test
    fun theBigFigureOfAPartPaidOrderIsWhatItsCodeAsks() {
        val state = request(partly, asks = "2.50")
        assertEquals(state.offeredCode?.asks, state.stillDue)
        assertEquals("2.50", state.stillDue?.value)
    }

    @Test
    fun aCodeShownAnywayForAPartPaidOrderStillLeadsWithWhatItAsks() {
        val state = request(partly, asks = "2.50").copy(check = CheckUi.Failed, codeRevealed = true)
        assertEquals("2.50", state.stillDue?.value)
    }

    @Test
    fun otherwiseTheTotalIsTheBigFigure() {
        assertNull(request(OrderStatusUi.AwaitingPayment, asks = "12.50").stillDue)
        assertNull(request(OrderStatusUi.Paid(finalized = true), asks = "0.00").stillDue)
        assertNull(request(OrderStatusUi.Expired, asks = "2.50").stillDue)
        assertNull(request(partly, asks = "2.50").copy(check = CheckUi.Failed).stillDue)
    }

    @Test
    fun aTransferSaysWhetherItWasReturnedIsOnItsWayOrNeedsAction() {
        val duplicate = listOf(IssueUi.DuplicatePayment(SIGNATURE, "1 USDC"))
        assertEquals(TransferMark.Refunded, mark(TransferRefundUi.Refunded("1 USDC"), duplicate))
        val checked = TransferRefundUi.InProgress(null, setOf(RefundNote.Checked))
        assertEquals(TransferMark.OnItsWay, mark(checked, duplicate))
        assertEquals(TransferMark.Started, mark(TransferRefundUi.InProgress(null), duplicate))
        assertEquals(TransferMark.NeedsAction, mark(TransferRefundUi.Undetermined("1", null), emptyList()))
        assertEquals(TransferMark.NeedsAction, mark(TransferRefundUi.Available, duplicate))
        assertEquals(TransferMark.NeedsAction, mark(TransferRefundUi.PartlyRefunded("1 USDC"), duplicate))
        assertEquals(TransferMark.PartlyRefunded, mark(TransferRefundUi.PartlyRefunded("1 USDC"), emptyList()))
        assertNull(mark(TransferRefundUi.Available, emptyList()))
        assertNull(mark(TransferRefundUi.AwaitingFinality, duplicate))
        assertNull(mark(TransferRefundUi.Available, listOf(IssueUi.DuplicatePayment("other", "1 USDC"))))
    }

    @Test
    fun aNoticeStopsWarningOnlyWhenSettledWithNothingUnderWay() {
        assertEquals(true, IssueUi.Overpaid(SIGNATURE, "1 USDC", settled = true).isResolved())
        assertEquals(false, IssueUi.Overpaid(SIGNATURE, "1 USDC").isResolved())
        val pending = PendingRefundUi(SIGNATURE, unresolved = true)
        assertEquals(false, IssueUi.LatePayment(SIGNATURE, pending, settled = true).isResolved())
        assertEquals(false, IssueUi.Ambiguous(SIGNATURE).isResolved())
    }

    private fun mark(
        refund: TransferRefundUi,
        issues: List<IssueUi>,
    ) = transferMark(TransferUi(SIGNATURE, AmountUi("1", "USDC"), null, null, true, refund), issues)

    private fun request(
        status: OrderStatusUi,
        asks: String,
    ) = RequestUi(
        amount = AmountUi("12.50", "USDC"),
        note = null,
        code = PaymentCodeUi("solana:x", AmountUi(asks, "USDC")),
        status = status,
        secondsLeft = 60,
        nfc = NfcUi.Ready,
    )
}

private const val SIGNATURE = "signature"
