package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.designsystem.iconScale
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PaymentCodeUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.model.isSettled
import io.github.antik21.arrivals.sample.model.isWaiting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RequestUiTest {
    private val partial = OrderStatusUi.PartiallyPaid("10 USDC", "2.50 USDC")
    private val confirmed = OrderStatusUi.Paid(finalized = false)
    private val paid = OrderStatusUi.Paid(finalized = true)
    private val all =
        listOf(
            OrderStatusUi.AwaitingPayment,
            partial,
            confirmed,
            paid,
            OrderStatusUi.Expired,
            OrderStatusUi.Unknown,
        )

    @Test
    fun aCodeCannotExistWithoutItsAmount() {
        assertFailsWith<IllegalArgumentException> { PaymentCodeUi("solana:x", AmountUi("", "USDC")) }
        assertFailsWith<IllegalArgumentException> { PaymentCodeUi("solana:x", AmountUi("2.50", " ")) }
        assertFailsWith<IllegalArgumentException> { PaymentCodeUi("", AmountUi("2.50", "USDC")) }
    }

    @Test
    fun aPartPaidCodeKeepsTheTotalApartFromWhatItAsks() {
        val state = request(partial)

        assertEquals("12.50 USDC", state.amount.text)
        assertEquals("2.50 USDC", state.offeredCode?.asks?.text)
    }

    @Test
    fun theCodeIsOfferedOnlyWhileMoneyIsKnownToBeDue() {
        val due = listOf(OrderStatusUi.AwaitingPayment, partial)
        for (status in all) {
            for (check in CheckUi.entries) {
                val state = request(status).copy(check = check)
                val expected =
                    when {
                        check == CheckUi.Failed -> false
                        check == CheckUi.First && status == OrderStatusUi.Unknown -> true
                        else -> status in due
                    }
                assertEquals(expected, state.offeredCode != null, "$status $check")
            }
        }
    }

    @Test
    fun revealingBringsTheCodeBackOnlyForAnUncheckedOrder() {
        for (status in all) {
            val state = request(status).copy(check = CheckUi.Failed, codeRevealed = true)
            assertEquals(status !is OrderStatusUi.Paid, state.offeredCode != null, "$status")
        }
    }

    @Test
    fun aFailingCheckNeverTakesBackASeenPayment() {
        for (status in all) {
            val expected = if (status is OrderStatusUi.Paid) status else OrderStatusUi.Unknown
            assertEquals(expected, request(status).copy(check = CheckUi.Failed).shownStatus)
        }
    }

    @Test
    fun oneFailedCheckKeepsStateAndCode() {
        val before = request(OrderStatusUi.AwaitingPayment)
        val after = before.checked(OrderStatusUi.AwaitingPayment, CheckUi.Retrying)

        assertEquals(before.shownStatus, after.shownStatus)
        assertEquals(before.offeredCode, after.offeredCode)
    }

    @Test
    fun theChoiceToShowTheCodeEndsWithTheStatus() {
        val revealed = request(OrderStatusUi.Unknown).copy(codeRevealed = true)

        assertTrue(revealed.checked(OrderStatusUi.Unknown, CheckUi.Failed).codeRevealed)
        val paidSince = revealed.checked(confirmed, CheckUi.Current)
        assertFalse(paidSince.codeRevealed)
        assertFalse(paidSince.checked(OrderStatusUi.Unknown, CheckUi.Failed).codeRevealed)
    }

    @Test
    fun onlyFinalPaymentAndExpirySettle() {
        assertEquals(listOf(paid, OrderStatusUi.Expired), all.filter { it.isSettled() })
    }

    @Test
    fun waitingCoversWhatTheChainCanStillChange() {
        assertEquals(listOf(OrderStatusUi.AwaitingPayment, partial, confirmed), all.filter { it.isWaiting() })
    }

    @Test
    fun iconsFollowTheFontScaleWithinLimits() {
        assertEquals(1f, iconScale(0.85f))
        assertEquals(1.3f, iconScale(1.3f))
        assertEquals(1.75f, iconScale(2f))
    }

    private fun request(status: OrderStatusUi) =
        RequestUi(
            amount = AmountUi("12.50", "USDC"),
            note = null,
            code = PaymentCodeUi("solana:x?amount=2.5", AmountUi("2.50", "USDC")),
            status = status,
            secondsLeft = null,
            nfc = NfcUi.Ready,
        )
}
