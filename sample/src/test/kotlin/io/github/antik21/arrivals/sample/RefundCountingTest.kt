package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.refund.UnfinishedRead
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.DismissAnswer
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.ReportAnswer
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.settled
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Money that left is counted, once, by its transaction, whatever the person said. */
private fun seen(signature: String) = SentRefund(sig(signature), Confirmation.Finalized, 1, null)

@RunWith(RobolectricTestRunner::class)
internal class RefundCountingTest : RefundFlowFixture() {
    private val key = TransferKey(PAY1, WALLET)

    private suspend fun settled() = store.all().settled(key)

    /** A: the wallet sent it, the node did not show it, the person wrongly said "not sent". Then B. */
    private suspend fun dismissedThenSecond() {
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        refund(4_000_000u)
        outcome = TransactionOutcome.Undetermined
        flow.resolve()
        flow.dismiss("r1")
        assertEquals(RefundState.Dismissed, store.all().single().state)
        refund(4_000_000u)
        outcome = TransactionOutcome.StillPossible
    }

    @Test
    fun bothMatchesAreMoneyThatLeft() =
        runBlocking<Unit> {
            dismissedThenSecond()
            search = RefundSearch.Found(listOf(seen("txB"), seen("txA")), null)
            flow.resolve()
            flow.reportSent("r2")

            assertEquals(8_000_000uL, settled(), store.all().joinToString { "${it.id} ${it.state} ${it.signature}" })
        }

    @Test
    fun aThirdRefundBeyondTheTransferIsRefused() =
        runBlocking<Unit> {
            dismissedThenSecond()
            search = RefundSearch.Found(listOf(seen("txB"), seen("txA")), null)
            flow.resolve()
            flow.reportSent("r2")

            // 8 of 10 have left; 6 more would make 14.
            val third = refund(6_000_000u)

            assertNotEquals(RefundAttempt.Unanswered(WalletProblem.Timeout), third, "the wallet was asked again")
        }

    @Test
    fun aMatchForAWronglyDismissedRefundIsNotLost() =
        runBlocking<Unit> {
            dismissedThenSecond()
            search = RefundSearch.Found(listOf(seen("txA")), null)
            flow.resolve()
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r2")

            assertEquals(4_000_000uL, settled(), store.all().joinToString { "${it.id} ${it.state} ${it.signature}" })
        }

    @Test
    fun aDismissedRefundThatShowsUpLaterIsNoticed() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r1")
            search = RefundSearch.Found(listOf(seen("txA")), null)

            clock.advance(Duration.ofMinutes(2))
            flow.resolve()

            assertEquals(RefundState.Landed, store.all().single().state)
        }

    @Test
    fun foundItWithOnlyTheEarlierMatchDoesNotTakeItsSignature() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            flow.resolve()
            flow.reportSent("r1")
            refund(4_000_000u)
            // Only the earlier transaction is on chain; the person sees the new one in the wallet, not sent yet.
            search = RefundSearch.Found(listOf(seen("txA")), null)
            flow.resolve()
            flow.reportSent("r2")

            val second = store.all().single { it.id == "r2" }
            assertNotEquals("txA", second.signature, "${second.state}")
        }

    @Test
    fun everyRefundThatShowsUpIsCountedBeforeANewOneIsOffered() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r1")
            clock.advance(Duration.ofDays(2))
            search = RefundSearch.Found(listOf(seen("txA")), null)

            assertEquals(RefundAttempt.Outdated, refund(10_000_000u))

            assertEquals(1, wallet.asked)
            assertEquals(4_000_000uL, settled())
        }

    @Test
    fun aHistoryThatCannotBeCheckedIsSaidBeforeTheWalletOpens() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.NotSigned(WalletProblem.Refused) }
            refund(4_000_000u)
            search = null

            assertEquals(RefundAttempt.Unchecked, refund(4_000_000u))
            assertEquals(1, wallet.asked)

            flow.send(order(), transfer(), usdc(4_000_000u), null, seen(), unchecked = true)
            assertEquals(2, wallet.asked)
        }

    @Test
    fun aRefundThatIsNotFinalHoldsBackTheNextOne() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.NotSigned(WalletProblem.Refused) }
            refund(4_000_000u)
            search = RefundSearch.Found(listOf(SentRefund(sig("soon"), Confirmation.Confirmed, 1, null)), null)

            assertEquals(RefundAttempt.NotFinalYet, refund(4_000_000u))
            assertEquals(1, wallet.asked)
        }

    @Test
    fun theFirstFoundItAfterAnIncompleteReadOnlySaysSo() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            flow.resolve()
            search = RefundSearch.NothingSeen(UnfinishedRead(null, null))

            assertEquals(ReportAnswer.Incomplete, flow.reportSent("r1"))
            assertEquals(RefundState.Undetermined, store.all().single().state)
            assertEquals(ReportAnswer.Taken, flow.reportSent("r1"))
        }

    @Test
    fun aDismissedRefundIsSearchedForAnHourAtTheSlowPace() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r1")
            clock.advance(Duration.ofMinutes(10))
            searched.clear()

            repeat(150) {
                flow.resolve()
                clock.advance(Duration.ofSeconds(4))
            }
            assertEquals(2, searched.size)

            clock.advance(Duration.ofHours(1))
            flow.resolve()
            assertEquals(2, searched.size)
        }

    private suspend fun dismissedFirst() {
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        refund(4_000_000u)
        outcome = TransactionOutcome.Undetermined
        flow.resolve()
        flow.dismiss("r1")
        outcome = TransactionOutcome.StillPossible
        clock.advance(Duration.ofSeconds(1))
    }

    private suspend fun record(id: String) = store.all().single { it.id == id }

    private fun found(vararg signatures: String) = RefundSearch.Found(signatures.map(::seen), null)

    @Test
    fun theOldestEqualRecordTakesTheTransaction() =
        runBlocking<Unit> {
            dismissedFirst()
            refund(4_000_000u)
            search = found("txA")
            clock.advance(Duration.ofMinutes(1))

            flow.resolve()

            assertEquals(RefundState.Landed, record("r1").state)
            assertEquals(true, record("r2").state.isOpen)
        }

    @Test
    fun aTransactionTheWalletNamedStaysWithItsRecord() =
        runBlocking<Unit> {
            dismissedFirst()
            wallet.answer = { SignResult.Sent(sig("named").base58) }
            refund(4_000_000u)
            search = found("named")
            clock.advance(Duration.ofMinutes(1))

            flow.resolve()

            assertEquals(RefundState.Landed, record("r2").state)
            assertEquals(RefundState.Dismissed, record("r1").state)
        }

    @Test
    fun aRefundTheAppSignedTakesNoOtherTransaction() =
        runBlocking<Unit> {
            dismissedFirst()
            wallet.answer = { SignResult.Signed(SIGNED) }
            refund(4_000_000u)
            clock.advance(Duration.ofMinutes(1))
            search = found("other", "txA")

            flow.resolve()

            assertEquals(RefundState.Signed, record("r2").state)
            assertEquals(3, store.all().size)
        }

    @Test
    fun whatTheNodeCouldNotReturnLeavesTheReadIncomplete() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(4_000_000u)
            outcome = TransactionOutcome.DidNotLand
            search = RefundSearch.NothingSeen(UnfinishedRead(null, null, setOf(sig("unread"))))

            repeat(3) {
                flow.resolve()
                clock.advance(Duration.ofMinutes(1))
            }

            assertEquals(listOf<String?>(null, null), resumed, "the next search must read from the newest again")
            assertEquals(true, RefundNote.HistoryUnread in flow.notes.value["r1"].orEmpty())
            assertEquals(DismissAnswer.Closed, flow.dismiss("r1"), "it was already said on the card")
            assertEquals(RefundAttempt.Unchecked, refund(4_000_000u))
        }

    @Test
    fun aRefundFoundForAnotherPaymentEndsTheOffer() =
        runBlocking<Unit> {
            val second = transfer(signature = PAY2)
            observed = listOf(transfer(), second)
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund(10_000_000u)
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r1")
            search = found("txA")
            clock.advance(Duration.ofHours(2))
            flow.resolve()
            val asked = wallet.asked

            val attempt = flow.send(order(), second, usdc(10_000_000u), null, seen())

            assertEquals(RefundAttempt.Outdated, attempt)
            assertEquals(asked, wallet.asked, "the excess would go out twice")
        }

    /** A refund of the first payment was said not sent; the second payment's form is on screen. */
    private suspend fun dismissedOnTheFirst(): String {
        observed = listOf(transfer(), transfer(signature = PAY2))
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        refund(10_000_000u)
        outcome = TransactionOutcome.Undetermined
        flow.resolve()
        flow.dismiss("r1")
        clock.advance(Duration.ofMinutes(2))
        search = found("txA")
        return seen()
    }

    private suspend fun signSecond(shown: String) =
        flow.send(order(), transfer(signature = PAY2), usdc(10_000_000u), null, shown)

    @Test
    fun whatLandedBeforeTheTapGotItsTurnEndsTheOffer() =
        runBlocking<Unit> {
            val shown = dismissedOnTheFirst()
            flow.resolve()
            assertEquals(RefundState.Landed, record("r1").state)
            val asked = wallet.asked
            val searches = searched.size

            assertEquals(RefundAttempt.Outdated, signSecond(shown))
            assertEquals(asked, wallet.asked)
            assertEquals(searches, searched.size, "a stale form is refused without asking the node")
        }

    @Test
    fun whatTheSearchBeforeSigningLandsEndsTheOffer() =
        runBlocking<Unit> {
            val shown = dismissedOnTheFirst()
            val asked = wallet.asked

            assertEquals(RefundAttempt.Outdated, signSecond(shown))
            assertEquals(asked, wallet.asked)
        }
}
