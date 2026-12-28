package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.Ledger
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.excess
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DismissUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.screen.DetailsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the form prefills, asks and says when the order got more than its price. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
internal class DetailsExcessTest : DetailsFixture() {
    private suspend fun typed(
        model: DetailsViewModel,
        transfer: String,
        amount: String,
    ): RefundUi {
        harness.page(model)
        model.startRefund(transfer)
        harness.page(model) { it.refund != null }
        model.amount(amount)
        return harness.page(model) { it.refund?.amount == amount }.refund!!
    }

    private suspend fun landed(
        units: ULong,
        from: ObservedTransfer = transfer(),
    ) {
        harness.flow.send(order(), from, usdc(units), null, harness.seen())
        harness.outcome = TransactionOutcome.Landed
        harness.flow.resolve()
        harness.outcome = TransactionOutcome.StillPossible
    }

    @Test
    fun onlyThePaymentThatMadeTheExcessIsPrefilled() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = "pay2"))
            val model = harness.model()
            harness.page(model)

            model.startRefund("pay1")
            val first = harness.page(model) { it.refund != null }.refund!!
            model.closeRefund()
            model.startRefund("pay2")
            val second = harness.page(model) { it.refund?.transferSignature == "pay2" }.refund!!

            assertEquals("" to listOf("pay2"), first.amount to first.excessFrom)
            assertEquals("10.00" to emptyList<String>(), second.amount to second.excessFrom)
        }

    @Test
    fun moreThanTheExcessWithNothingReturnedHasItsOwnWords() =
        runBlocking<Unit> {
            harness.seed(paid = 12_000_000u)

            assertEquals(BeyondUi.MoreThanExcess, typed(harness.model(), "pay1", "12").beyond)
        }

    @Test
    fun anExcessThatIsNotFinalNeedsItsOwnYes() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = "pay2", confirmation = Confirmation.Confirmed))
            val model = harness.model()

            assertEquals(BeyondUi.NotFinal, typed(model, "pay1", "10").beyond)
            model.sign()
            harness.settle()

            assertEquals(0, harness.walletAsked)
        }

    @Test
    fun aSecondRefundOfAnExactlyPaidOrderNeedsItsOwnYes() =
        runBlocking<Unit> {
            harness.seed()
            landed(4_000_000u)

            assertEquals(BeyondUi.Returned("4.00 USDC"), typed(harness.model(), "pay1", "4").beyond)
        }

    @Test
    fun onlyThePartOnAWordIsCalledSo() =
        runBlocking<Unit> {
            val second = transfer(signature = "pay2", amount = 3_000_000u)
            harness.seed()
            harness.add(second)
            landed(2_000_000u, second)
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), second, usdc(1_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Undetermined
            harness.flow.resolve()
            harness.flow.reportSent("r2")

            val issue = harness.page(harness.model()).issues.single() as IssueUi.DuplicatePayment

            assertEquals(true to "1.00 USDC", issue.settled to issue.stated)
        }

    @Test
    fun theCardKnowsThatAnEqualRefundIsAlreadyCounted() =
        runBlocking<Unit> {
            harness.seed()
            landed(2_000_000u)
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(), usdc(2_000_000u), null, harness.seen())

            val card = harness.page(harness.model()) { it.undetermined() != null }.undetermined()!!

            assertEquals(1, card.counted)
        }

    @Test
    fun anEqualRefundAcceptedOnAWordIsCountedOnTheCardToo() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(), usdc(2_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Undetermined
            harness.flow.resolve()
            harness.flow.reportSent("r1")
            harness.flow.send(order(), transfer(), usdc(2_000_000u), null, harness.seen())

            val card = harness.page(harness.model()) { it.undetermined() != null }.undetermined()!!

            assertEquals(1, card.counted)
        }

    @Test
    fun aRowSaysWhichPartRestsOnAWord() =
        runBlocking<Unit> {
            harness.seed()
            landed(2_000_000u)
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(), usdc(1_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Undetermined
            harness.flow.resolve()
            harness.flow.reportSent("r2")

            val refunded =
                harness
                    .page(harness.model())
                    .transfers
                    .single()
                    .refunded

            assertEquals("3.00 USDC" to "1.00 USDC", refunded?.amount to refunded?.stated)
        }
}
