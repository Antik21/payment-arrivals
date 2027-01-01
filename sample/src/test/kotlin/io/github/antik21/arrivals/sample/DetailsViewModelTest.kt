package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
internal class DetailsViewModelTest : DetailsFixture() {
    @Test
    fun aRestoredFormNeverOffersTheSameRefundAgain() =
        runBlocking<Unit> {
            harness.seed()
            val saved = androidx.lifecycle.SavedStateHandle()
            val first = harness.model(saved)
            first.startRefund(PAY1)
            first.amount("2")
            val survived = saved.survivor()
            harness.flow.send(order(), transfer(), usdc(2_000_000u), null, harness.seen())

            val restored = harness.model(survived)
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()
            harness.page(restored) { it.transfers.single().refundState is TransferRefundUi.PartlyRefunded }
            restored.sign()
            harness.settle()

            assertEquals(1, harness.walletAsked)
            assertNull(harness.page(restored).refund)
        }

    @Test
    fun theRefundAmountIsShownInPlainDigits() =
        runBlocking<Unit> {
            harness.seed()
            val model = harness.model(androidx.lifecycle.SavedStateHandle())
            model.startRefund(PAY1)
            model.amount("\u06F1\u066B\u06F5")

            assertEquals("1.5", harness.page(model) { it.refund != null }.refund?.amount)
        }

    @Test
    fun whatTheAppWritesIntoTheFormReplacesWhatTheFieldsHold() =
        runBlocking<Unit> {
            harness.seed()
            harness.refusal = RefundException.Reason.OffCurve
            val model = harness.model(androidx.lifecycle.SavedStateHandle())
            model.startRefund(PAY1)
            val opened = requireNotNull(harness.page(model) { it.refund != null }.refund).revision

            model.sign()

            val asked = harness.page(model) { it.refund?.recipient is RefundRecipientUi.Ask }.refund
            assertTrue(requireNotNull(asked).revision > opened)
        }

    @Test
    fun signingDropsTheSavedForm() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { kotlinx.coroutines.awaitCancellation() }
            val saved = androidx.lifecycle.SavedStateHandle()
            val model = harness.model(saved)
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.sign()
            harness.await { harness.walletAsked == 1 }

            assertNull(saved.get<String>("refund"))
            assertNull(harness.page(harness.model(saved.survivor())).refund)
        }

    @Test
    fun aRefundedExcessSettlesTheNoticeAndPrefillsNothing() =
        runBlocking<Unit> {
            harness.seed(12_000_000u)
            val model = harness.model()
            val before = harness.page(model).issues
            model.startRefund(PAY1)
            assertEquals("2.00", harness.page(model) { it.refund != null }.refund?.amount)
            model.sign()
            harness.page(model) { it.refund?.step is RefundStepUi.Sent }
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()
            model.closeRefund()

            val after = harness.page(model) { it.transfers.single().refundState is TransferRefundUi.PartlyRefunded }
            assertEquals(false, (before.single() as IssueUi.Overpaid).settled)
            assertEquals(listOf(IssueUi.Overpaid(PAY1, "2.00 USDC", settled = true)), after.issues)
            model.startRefund(PAY1)
            assertEquals("", harness.page(model) { it.refund != null }.refund?.amount)
        }

    @Test
    fun thePrefilledAmountCanBeSigned() =
        runBlocking<Unit> {
            harness.seed(1_125_000u)
            val model = harness.model()
            model.startRefund(PAY1)
            val form = harness.page(model) { it.refund != null }.refund!!
            assertNull(form.amountError)
            model.sign()
            harness.await { harness.sent == 1 }
            assertEquals(listOf<ULong>(1_125_000u), harness.builtAmounts)
        }

    @Test
    fun notSentIsRefusedWhileTheChainMayStillTakeIt() =
        runBlocking<Unit> {
            harness.seed()
            // Other bytes back: the wallet may have sent them itself, and their blockhash is alive.
            harness.answer = { SignResult.Signed(RefundHarness.signed(it).also { bytes -> bytes[65] = 8 }) }
            harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())
            harness.flow.resolve()

            harness.flow.dismiss("r1")

            assertEquals(
                RefundState.Undetermined,
                harness.store
                    .all()
                    .single()
                    .state,
            )
        }

    @Test
    fun notSentIsRefusedWithoutASignatureUntilTheBlockhashIsDead() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())

            harness.flow.dismiss("r1")

            assertEquals(
                RefundState.Undetermined,
                harness.store
                    .all()
                    .single()
                    .state,
            )
        }

    @Test
    fun aDeadBlockhashOffersTheDismissal() =
        runBlocking<Unit> {
            unanswered()
            val model = harness.model()
            harness.flow.resolve()
            assertEquals(false, harness.page(model).undetermined()?.canDismiss)
            model.dismiss("r1")
            harness.page(model) { it.undetermined()?.answer == DismissUi.StillPossible }

            harness.outcome = TransactionOutcome.DidNotLand
            harness.flow.resolve()
            harness.page(model) { it.undetermined()?.canDismiss == true }
            model.dismiss("r1")

            harness.page(model) { it.row() == TransferRefundUi.Available }
        }

    @Test
    fun aReportedRefundShowsAsStated() =
        runBlocking<Unit> {
            unanswered()
            val model = harness.model()

            model.reportSent("r1")

            val page = harness.page(model) { it.transfers.single().refunded != null }
            assertEquals(TransferRefundUi.Refunded("10.00 USDC", RefundProof.Stated), page.row())
        }

    @Test
    fun aRefundTheWalletSentIsReportedAsRequested() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.Sent(sig("walletSignature").base58) }
            harness.flow.send(order(), transfer(), usdc(10_000_000u), null, harness.seen())
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()

            val row = harness.page(harness.model()).transfers.single()

            assertEquals(RefundProof.Requested, row.refunded?.proof)
        }

    @Test
    fun aFormOpenWhileARefundSettlesIsClosed() =
        runBlocking<Unit> {
            harness.seed()
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }

            harness.flow.send(order(), transfer(), usdc(2_000_000u), null, harness.seen())
            harness.page(model) { it.refund == null }
            harness.outcome = TransactionOutcome.Landed
            harness.flow.resolve()
            model.sign()
            harness.settle()

            assertEquals(1, harness.walletAsked)
            assertNull(harness.page(model).refund)
            assertTrue(harness.page(model).formClosed)
            model.startRefund(PAY1)
            assertFalse(harness.page(model) { it.refund != null }.formClosed)
        }

    @Test
    fun typingAfterAnUnansweredRequestDoesNotBringTheButtonBack() =
        runBlocking<Unit> {
            harness.seed()
            harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            val model = harness.model()
            model.startRefund(PAY1)
            harness.page(model) { it.refund != null }
            model.sign()
            harness.page(model) { it.refund?.step is RefundStepUi.Problem }

            val said = harness.page(model).refund!!
            model.amount("1")
            // Nothing changes but that the fields are told to read the model again.
            val after = harness.page(model).refund!!
            assertEquals(said.copy(revision = after.revision), after)
            model.sign()
            harness.settle()

            assertEquals(after, harness.page(model).refund)
            assertEquals(1, harness.walletAsked)
        }
}
