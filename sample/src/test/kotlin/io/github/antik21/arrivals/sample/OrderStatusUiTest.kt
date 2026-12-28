package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.designsystem.Tone
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.style
import kotlin.test.Test
import kotlin.test.assertEquals

class OrderStatusUiTest {
    private val all =
        listOf(
            OrderStatusUi.AwaitingPayment,
            OrderStatusUi.Expired,
            OrderStatusUi.PartiallyPaid("1", "2"),
            OrderStatusUi.Paid(finalized = false),
            OrderStatusUi.Paid(finalized = true),
            OrderStatusUi.Unknown,
        )

    @Test
    fun everyStatusHasItsOwnWordsIconAndTone() {
        val styles = all.map { it.style() }
        assertEquals(all.size, styles.map { it.label }.toSet().size)
        assertEquals(all.size, styles.map { it.explanation }.toSet().size)
        assertEquals(all.size, styles.map { it.icon }.toSet().size)
        assertEquals(all.size, styles.map { it.tone }.toSet().size)
    }

    @Test
    fun onlyAFinalizedPaymentLooksSettled() {
        assertEquals(listOf(OrderStatusUi.Paid(finalized = true)), all.filter { it.style().tone == Tone.Success })
    }

    @Test
    fun theCheckMarkBelongsToAFinalPaymentOnly() {
        assertEquals(R.drawable.ic_settling, OrderStatusUi.Paid(finalized = false).style().icon)
        assertEquals(
            listOf(OrderStatusUi.Paid(finalized = true)),
            all.filter { it.style().icon == R.drawable.ic_finalized },
        )
    }
}
