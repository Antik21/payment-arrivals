package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundException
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
internal class DetailsOutcomeTest : DetailsFixture() {
    @Test
    fun aRefundedDuplicateSettlesItsNotice() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = PAY2, amount = 3_000_000u))
            val model = harness.model()
            model.startRefund(PAY2)
            assertEquals("3.00", harness.page(model) { it.refund != null }.refund?.amount)
            model.sign()
            harness.page(model) { it.refund?.step is RefundStepUi.Sent }
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()

            val page = harness.page(model) { it.transfers.any { row -> row.refunded != null } }

            assertEquals(listOf(IssueUi.DuplicatePayment(PAY2, "3.00 USDC", settled = true)), page.issues)
        }

    @Test
    fun aDeclinedRequestCanBeRepeated() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.NotSigned(WalletProblem.Refused) }
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.sign()
            harness.page(model) { (it.refund?.step as? RefundStepUi.Problem)?.canRetry == true }
            model.sign()

            harness.await { harness.walletAsked == 2 }
        }

    @Test
    fun theTypedAmountAndAddressAreWhatIsSignedAndOnlyOnce() =
        runBlocking<Unit> {
            harness.seed(observed = transfer(payer = null))
            val answer = CompletableDeferred<SignResult>()
            harness.answer = { answer.await() }
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.amount("2.5")
            model.sign()
            harness.settle()
            assertEquals(0, harness.walletAsked, "signed without an address")

            model.address(OTHER_REFERENCE.base58)
            model.sign()
            model.sign()
            harness.await { harness.walletAsked == 1 }
            harness.settle()
            // A second tap must not even reach the flow, whose "busy" answer would replace the waiting state.
            assertEquals(RefundStepUi.InWallet, harness.page(model).refund?.step)
            answer.complete(SignResult.Signed(RefundHarness.signed(1)))
            harness.page(model) { it.refund?.step is RefundStepUi.Sent }

            assertEquals(listOf<ULong>(2_500_000u), harness.builtAmounts)
            assertEquals(listOf<Address?>(OTHER_REFERENCE), harness.builtDestinations)
            assertEquals(1, harness.walletAsked)
        }

    @Test
    fun aRefusedDestinationIsExplainedAndAnotherIsAsked() =
        runBlocking<Unit> {
            harness.seed()
            harness.refusal = RefundException.Reason.ProgramAccount
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.sign()

            val refused = harness.page(model) { it.refund?.recipient is RefundRecipientUi.Ask }.refund!!
            assertEquals(RefundException.Reason.ProgramAccount, (refused.recipient as RefundRecipientUi.Ask).refusal)
            model.address(OTHER_REFERENCE.base58)
            model.sign()
            harness.await { harness.sent == 1 }
            assertEquals(listOf<Address?>(OTHER_REFERENCE), harness.builtDestinations)
        }

    @Test
    fun aTransferThatIsNotFinalIsNotRefundable() =
        runBlocking<Unit> {
            harness.seed(observed = transfer(confirmation = Confirmation.Confirmed))
            val model = harness.model()
            assertEquals(TransferRefundUi.AwaitingFinality, harness.page(model).row())

            model.startRefund(PAY1)
            harness.settle()

            assertNull(harness.page(model).refund)
        }

    @Test
    fun anUndeterminedRefundIsNeverShownAsAvailable() =
        runBlocking<Unit> {
            unanswered(1_000_000u)

            assertTrue(harness.page(harness.model()).row() is TransferRefundUi.Undetermined)
        }

    @Test
    fun theNoticeSaysThatARefundOfItIsUnresolved() =
        runBlocking<Unit> {
            harness.seed(12_000_000u)
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(amount = 12_000_000u), usdc(2_000_000u), null, harness.seen())

            val issue = harness.page(harness.model()).issues.single()

            assertEquals(PendingRefundUi(PAY1, unresolved = true), (issue as IssueUi.Overpaid).pending)
        }

    @Test
    fun refundingOneOfTwoPaymentsSettlesTheExcessOfTheOrder() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = PAY2, amount = 10_000_000u))
            val model = harness.model()

            // Typed: the first payment is not the one the excess came from.
            refundFromFirst(model, "10")

            val issue = harness.page(model).issues.single() as IssueUi.DuplicatePayment
            assertTrue(issue.settled, "$issue")
            assertEquals("", secondForm(model).amount)
        }

    @Test
    fun anExcessSplitAcrossPaymentsIsReturnedOnce() =
        runBlocking<Unit> {
            harness.seed(6_000_000u)
            harness.add(transfer(signature = PAY2, amount = 6_000_000u))
            val model = harness.model()

            refundFromFirst(model, "2")

            assertTrue((harness.page(model).issues.single() as IssueUi.Overpaid).settled)
            assertEquals("", secondForm(model).amount)
        }

    @Test
    fun theOpenSheetFollowsTheRecordToItsResult() =
        runBlocking<Unit> {
            harness.seed()
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.sign()
            harness.page(model) { it.refund?.step is RefundStepUi.Sent }

            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()

            val page = harness.page(model) { it.transfers.single().refundState is TransferRefundUi.Refunded }
            assertEquals(
                RefundStepUi.Finished(true, page.refund?.let { (it.step as? RefundStepUi.Finished)?.signature }),
                page.refund?.step,
            )
        }

    @Test
    fun anUndeterminedRefundSaysWhatToLookFor() =
        runBlocking<Unit> {
            unanswered(2_000_000u)

            val card = harness.page(harness.model()).undetermined()!!

            assertEquals("2.00 USDC", card.amount)
            assertEquals(PAYER.base58, card.destination)
            assertEquals("refund:o1:$PAY1", card.memo)
            assertTrue(card.time.isNotBlank())
            assertFalse(card.bounded)
        }

    @Test
    fun anOpenRefundOnOnePaymentMarksTheNoticeOfTheOrder() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = PAY2, amount = 3_000_000u))
            harness.flow.send(order(), transfer(), usdc(3_000_000u), null, harness.seen())

            val issue = harness.page(harness.model()).issues.single() as IssueUi.DuplicatePayment

            assertEquals(PendingRefundUi(PAY1, unresolved = false), issue.pending)
            assertFalse(issue.settled)
        }

    @Test
    fun aPaymentThatIsNotFinalNeverJustifiesASuggestion() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = PAY2, amount = 10_000_000u, confirmation = Confirmation.Confirmed))
            val model = harness.model()

            model.startRefund(PAY1)

            assertEquals("", harness.page(model) { it.refund != null }.refund?.amount)
        }

    @Test
    fun aRefusedReportIsExplained() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.Signed(RefundHarness.signed(it).also { bytes -> bytes[65] = 8 }) }
            harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.DidNotLand
            val model = harness.model()

            model.reportSent("r1")

            harness.page(model) { it.undetermined()?.answer == DismissUi.NotOnChain }
        }

    private suspend fun paidTwiceWithOneRefundUnderWay(): DetailsViewModel {
        harness.seed()
        harness.add(transfer(signature = PAY2))
        harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())
        val model = harness.model()
        harness.page(model)
        model.startRefund(PAY2)
        harness.page(model) { it.refund != null }
        model.amount("10")
        return model
    }

    @Test
    fun givingBackThePaymentItselfNeedsItsOwnYes() =
        runBlocking<Unit> {
            val model = paidTwiceWithOneRefundUnderWay()

            val beyond = harness.page(model) { it.refund?.amount == "10" }.refund?.beyond
            assertEquals(BeyondUi.Returned("10.00 USDC"), beyond)
            model.sign()
            harness.settle()
            assertEquals(1, harness.walletAsked)

            model.sign(beyondConfirmed = true)
            harness.await { harness.walletAsked == 2 }
        }

    @Test
    fun aRefundedLatePaymentSaysSo() =
        runBlocking<Unit> {
            harness.seed(observed = transfer().copy(blockTime = START + Duration.ofHours(1)))
            val model = harness.model()
            harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()

            val late =
                harness
                    .page(model)
                    .issues
                    .filterIsInstance<IssueUi.LatePayment>()
                    .single()

            assertTrue(late.settled)
            assertNull(late.stated)
        }

    @Test
    fun whatRestsOnAWordIsSaidSo() =
        runBlocking<Unit> {
            harness.seed()
            harness.add(transfer(signature = PAY2, amount = 3_000_000u))
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(), usdc(3_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Undetermined
            harness.flow.resolve()
            harness.flow.reportSent("r1")

            val issue = harness.page(harness.model()).issues.single() as IssueUi.DuplicatePayment

            assertTrue(issue.settled)
            assertEquals("3.00 USDC", issue.stated)
        }

    @Test
    fun aStorageFailureIsNotBlamedOnTheNode() =
        runBlocking<Unit> {
            unanswered()
            val model = harness.model()
            harness.page(model) { it.undetermined() != null }
            harness.broken = true

            model.reportSent("r1")

            harness.page(model) { it.undetermined()?.answer == DismissUi.StorageFailed }
        }

    @Test
    fun aTransactionNamingSeveralOrdersIsNoExcess() {
        val shared = transfer(signature = "both", amount = 50_000_000u)
        val ledger =
            Ledger(
                listOf(order(), order(id = "o2", reference = OTHER_REFERENCE)),
                listOf(shared.copy(accountKeys = setOf(WALLET, REFERENCE, OTHER_REFERENCE)), transfer()),
            )

        val excess = ledger.views(START, Duration.ZERO).first { it.order.id == "o1" }.excess(emptyList())

        assertEquals(0uL, excess.total)
    }
}
