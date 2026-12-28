package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.RefundStepUi
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
internal class DetailsChoicesTest : DetailsFixture() {
    @Test
    fun aRefundSignedWithoutAConnectionIsNotBlamedOnTheFee() =
        runBlocking<Unit> {
            harness.seed()
            harness.sendFails = true
            val model = harness.model()
            model.startRefund("pay1")
            harness.page(model) { it.refund != null }
            model.sign()

            val step = harness.page(model) { it.refund?.step is RefundStepUi.Problem }.refund!!.step

            assertNotEquals(R.string.refund_problem_not_accepted, (step as RefundStepUi.Problem).problem.message)
        }

    @Test
    fun theCodeCanBeOpenedAgainOnlyWhileTheOrderTakesAPayment() =
        runBlocking<Unit> {
            harness.seed(observed = transfer(amount = 4_000_000u))
            val model = harness.model()

            assertTrue(harness.page(model).canShowCode, "partly paid")
            harness.add(transfer(signature = "pay2", amount = 6_000_000u))
            assertFalse(harness.page(model) { it.transfers.size == 2 }.canShowCode, "paid")
        }

    @Test
    fun aLatePaymentIsNotPushedTowardsARefund() {
        val text = RuntimeEnvironment.getApplication().getString(R.string.issue_late_about)

        assertFalse(text.contains("refund", ignoreCase = true), text)
    }
}
