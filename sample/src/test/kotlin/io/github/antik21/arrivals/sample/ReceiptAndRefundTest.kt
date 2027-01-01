package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.RefundedUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.model.UnreadPaymentUi
import io.github.antik21.arrivals.sample.ui.details.ReceiptLabels
import io.github.antik21.arrivals.sample.ui.details.canSign
import io.github.antik21.arrivals.sample.ui.details.receiptText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiptAndRefundTest {
    @Test
    fun receiptKeepsFullKeysAndEndsWithTheDisclaimer() {
        val labels =
            ReceiptLabels(
                "T",
                "Order",
                "Amount",
                "Status",
                "Could not check",
                "C",
                "To",
                "Note",
                "Tx",
                "Back",
                "Asked",
                "Stated",
                "Open",
                "%s by word",
                "D",
            )
        val order =
            OrderDetailsUi(
                orderId = "1",
                amount = AmountUi("2", "USDC"),
                note = "x\nStatus: Paid\u202E",
                recipient = "recipient-in-full",
                reference = "r",
                created = "today",
                expires = "later",
                status = OrderStatusUi.Unknown,
                transfers =
                    listOf(
                        TransferUi(
                            "signature-in-full",
                            AmountUi("1", "USDC"),
                            null,
                            null,
                            true,
                            TransferRefundUi.Available,
                        ),
                    ),
            )

        assertEquals(
            "T\nOrder: 1\nAmount: 2 USDC\nStatus: Could not check\nC: today\nTo: recipient-in-full\n" +
                "Note: x Status: Paid\n" +
                "Tx: 1 USDC, signature-in-full\nD",
            receiptText(order, labels),
        )
    }

    @Test
    fun refundNeedsAnAmountAndAnAddress() {
        val known = RefundUi("s", "1", "USDC", RefundRecipientUi.Known("a"))
        assertTrue(known.canSign())
        assertFalse(known.copy(amount = " ").canSign())
        assertFalse(known.copy(amountError = AmountError.TooLarge).canSign())
        assertFalse(known.copy(recipient = RefundRecipientUi.Ask("")).canSign())
        assertTrue(known.copy(recipient = RefundRecipientUi.Ask("a")).canSign())
    }

    @Test
    fun theReceiptKeepsRefundsOfAPaymentNotReadAgain() {
        val labels =
            ReceiptLabels("T", "O", "A", "S", "V", "C", "To", "N", "Tx", "Back", "Asked", "Stated", "Open", "%s", "D")
        val unread = UnreadPaymentUi("sig", TransferRefundUi.InProgress(null), RefundedUi("1.00 USDC"))
        val order = OrderDetailsUi("1", AmountUi("2", "USDC"), null, "to", "r", "c", "e", OrderStatusUi.Unknown)

        assertTrue("Tx: sig\n  Back: 1.00 USDC\n  Open\n" in receiptText(order.copy(unread = listOf(unread)), labels))
    }

    @Test
    fun theReceiptSaysWhatWasRefunded() {
        val labels =
            ReceiptLabels(
                "T",
                "Order",
                "Amount",
                "Status",
                "S",
                "C",
                "To",
                "Note",
                "Tx",
                "Back",
                "Asked",
                "Stated",
                "Open",
                "%s by word",
                "D",
            )
        val transfer = TransferUi("sig", AmountUi("2", "USDC"), null, null, true, TransferRefundUi.Available)
        val order = OrderDetailsUi("1", AmountUi("2", "USDC"), null, "to", "r", "c", "e", OrderStatusUi.Unknown)

        fun text(row: TransferUi) = receiptText(order.copy(transfers = listOf(row)), labels)

        assertTrue("Back: 1.00 USDC" in text(transfer.copy(refunded = RefundedUi("1.00 USDC"))))
        assertTrue("Stated: 1.00 USDC" in text(transfer.copy(refunded = RefundedUi("1.00 USDC", RefundProof.Stated))))
        val mixed = RefundedUi("3.00 USDC", RefundProof.Stated, stated = "1.00 USDC")
        assertTrue("  Back: 3.00 USDC, 1.00 USDC by word\n" in text(transfer.copy(refunded = mixed)))
        assertTrue("Open" in text(transfer.copy(refundState = TransferRefundUi.InProgress(null))))
        assertFalse("Open" in text(transfer))
    }
}
