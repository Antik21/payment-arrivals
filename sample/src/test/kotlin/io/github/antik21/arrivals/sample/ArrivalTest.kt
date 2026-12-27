package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.designsystem.Stage
import io.github.antik21.arrivals.sample.model.Celebration
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.ui.stageOf
import kotlin.test.Test
import kotlin.test.assertEquals

class ArrivalTest {
    private val waiting = OrderStatusUi.AwaitingPayment
    private val confirmed = OrderStatusUi.Paid(finalized = false)
    private val final = OrderStatusUi.Paid(finalized = true)

    /** How often it plays while one screen watches these statuses. */
    private fun plays(vararg statuses: OrderStatusUi): Int {
        var memory = Celebration()
        return statuses.count { status ->
            val step = memory.after(status)
            memory = step.memory
            step.play
        }
    }

    @Test
    fun playsOnceWhenAWaitingOrderTurnsFinal() {
        assertEquals(1, plays(waiting, confirmed, final, final))
        assertEquals(1, plays(confirmed, final, waiting, final))
        assertEquals(1, plays(OrderStatusUi.PartiallyPaid("1", "2"), final))
        assertEquals(1, plays(waiting, OrderStatusUi.Unknown, final))
    }

    /** Also a screen that comes back from the details or a rotation: it starts with no memory. */
    @Test
    fun anAlreadyFinalOrderStaysQuiet() {
        assertEquals(0, plays(final, final))
        assertEquals(0, plays(OrderStatusUi.Unknown, final))
    }

    @Test
    fun nothingButFinalPlays() {
        assertEquals(0, plays(waiting, confirmed, OrderStatusUi.Expired, OrderStatusUi.Unknown))
    }

    @Test
    fun onlyAFinalPaymentIsStagedAsArrived() {
        val statuses =
            listOf(
                waiting,
                OrderStatusUi.PartiallyPaid("1", "2"),
                confirmed,
                final,
                OrderStatusUi.Expired,
                OrderStatusUi.Unknown,
            )
        for (check in CheckUi.entries) {
            assertEquals(listOf(final), statuses.filter { stageOf(it, check) == Stage.Arrived })
        }
        assertEquals(Stage.Checking, stageOf(OrderStatusUi.Unknown, CheckUi.First))
        assertEquals(Stage.Unverified, stageOf(OrderStatusUi.Unknown, CheckUi.Current))
    }
}
