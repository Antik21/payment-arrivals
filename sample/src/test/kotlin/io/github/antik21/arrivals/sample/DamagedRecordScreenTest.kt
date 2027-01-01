package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DamagedRefundUi
import io.github.antik21.arrivals.sample.model.DamagedState
import io.github.antik21.arrivals.sample.model.RefundStepUi
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/** A record that names no payment: the person sees it and answers for the next refund. */
@RunWith(RobolectricTestRunner::class)
internal class DamagedRecordScreenTest : DetailsFixture() {
    @Test
    fun anotherRefundNeedsItsOwnYesThatNamesTheRecord() =
        runBlocking<Unit> {
            // Overpaid, so that the excess alone would not make the app ask.
            val paid = transfer(amount = 20_000_000u)
            harness.seed(observed = paid)
            harness.answer = { SignResult.Sent(sig("mine").base58) }
            harness.flow.send(order(), paid, usdc(4_000_000u), null, harness.seen())
            harness.database.corrupt("UPDATE refunds SET transferSignature = 'junk'")
            harness.board.reloadRefunds()
            val model = harness.model()

            val unread = harness.page(model) { it.unread.isNotEmpty() }.unread.single()
            assertEquals(true, unread.damaged)
            model.startRefund(PAY1)
            assertEquals("", harness.page(model) { it.refund != null }.refund?.amount)
            model.amount("2")
            val form = harness.page(model) { it.refund?.beyond != null }.refund
            assertEquals(
                BeyondUi.Damaged(listOf(DamagedRefundUi("4.00 USDC", DamagedState.Open))),
                form?.beyond,
            )

            model.sign()
            harness.settle()
            assertEquals(1, harness.walletAsked)

            model.sign(beyondConfirmed = true)
            harness.page(model) { it.refund?.step != RefundStepUi.Editing && it.refund?.step != RefundStepUi.InWallet }
            assertEquals(2, harness.walletAsked)
        }
}
