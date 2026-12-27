package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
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
        val labels = ReceiptLabels("T", "Order", "Amount", "Status", "Could not check", "C", "To", "Note", "Tx", "D")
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
}
