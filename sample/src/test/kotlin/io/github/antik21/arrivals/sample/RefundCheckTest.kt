package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.logic.SendFailure
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A check that fails is told as one, and somebody else's timeout is not taken for our own cancellation. */
@RunWith(RobolectricTestRunner::class)
internal class RefundCheckTest : RefundFlowFixture() {
    private suspend fun timeOut(): Nothing = withTimeout(1) { awaitCancellation() }

    private fun notes() = flow.notes.value[runBlocking { only().id }].orEmpty()

    private suspend fun killedWithTheWalletOpen() {
        wallet.answer = { awaitCancellation() }
        kotlinx.coroutines.coroutineScope {
            val attempt = async { refund() }
            while (wallet.asked == 0) kotlinx.coroutines.delay(5)
            attempt.cancelAndJoin()
        }
        assertEquals(RefundState.Signing, only().state)
        killProcess()
    }

    @Test
    fun aCheckThatThrowsSomethingElseSaysSo() =
        runBlocking<Unit> {
            refund()
            onOutcome = { error("bug") }
            killProcess()

            flow.resolve()

            assertEquals(setOf(RefundNote.CheckFailed), notes() - RefundNote.Offline)
        }

    @Test
    fun aCheckThatCannotWriteSaysSo() =
        runBlocking<Unit> {
            killedWithTheWalletOpen()
            wrapStore = { real ->
                object : RefundStore by real {
                    override suspend fun markUndetermined(
                        id: String,
                        signature: String?,
                    ): Unit = throw android.database.sqlite.SQLiteFullException("disk")
                }
            }
            flow = newFlow()

            flow.resolve()

            assertEquals(RefundState.Signing, only().state)
            assertEquals(setOf(RefundNote.CheckFailed), notes() - RefundNote.Offline)
        }

    @Test
    fun theNoteGoesOnceACheckGetsAnAnswer() =
        runBlocking<Unit> {
            refund()
            onOutcome = { error("bug") }
            flow.resolve()
            onOutcome = {}
            outcome = TransactionOutcome.StillPossible

            flow.resolve()

            assertTrue(RefundNote.CheckFailed !in notes())
        }

    @Test
    fun aFailedSearchSaysSoUntilASearchSucceeds() =
        runBlocking<Unit> {
            changedByTheWallet()
            onFind = { error("bug") }
            flow.resolve()
            assertTrue(RefundNote.SearchFailed in notes())

            onFind = {}
            clock.advance(Duration.ofMinutes(10))
            flow.resolve()

            assertTrue(RefundNote.SearchFailed !in notes())
        }

    // The watch does not search for a transaction the app built itself, but a failure has to be tried again.
    @Test
    fun aSearchThatFailedBeforeAnotherSignatureIsTriedAgain() =
        runBlocking<Unit> {
            refund()
            observed = listOf(transfer(), transfer(PAY2))
            onFind = { error("bug") }
            flow.send(order(), transfer(PAY2), usdc(1u), null, seen())
            val first = store.all().first().id
            assertTrue(RefundNote.SearchFailed in flow.notes.value[first].orEmpty())

            onFind = {}
            clock.advance(Duration.ofMinutes(10))
            flow.resolve()

            assertTrue(RefundNote.SearchFailed !in flow.notes.value[first].orEmpty())
        }

    @Test
    fun aSearchThatSucceedsDoesNotHideThatTheOutcomeCheckFailed() =
        runBlocking<Unit> {
            changedByTheWallet()
            onOutcome = { error("bug") }

            flow.resolve()

            assertTrue(searched.isNotEmpty())
            assertTrue(RefundNote.CheckFailed in notes())
        }

    // Nothing asks about it again, so nothing else would take the note away.
    @Test
    fun aFailedCheckOfARecordNeverAskedAboutAgainDoesNotStayForEver() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Failed) }
            refund()
            outcome = TransactionOutcome.DidNotLand
            flow.resolve()
            assertTrue(only().expired)
            onOutcome = { error("bug") }
            flow.dismiss(only().id)
            assertTrue(RefundNote.CheckFailed in notes())

            onOutcome = {}
            flow.resolve()

            assertTrue(RefundNote.CheckFailed !in notes())
        }

    @Test
    fun aRefundIsNotCalledCheckedBeforeTheChainAnswered() =
        runBlocking<Unit> {
            refund()
            killProcess()
            assertTrue(RefundNote.Checked !in notes())
            outcome = null
            flow.resolve()
            assertTrue(RefundNote.Checked !in notes())

            outcome = TransactionOutcome.StillPossible
            flow.resolve()

            assertTrue(RefundNote.Checked in notes())
        }

    @Test
    fun aWalletThatTimesOutInsideIsAnUnansweredWallet() =
        runBlocking<Unit> {
            wallet.answer = { timeOut() }

            val attempt = refund()

            assertEquals(RefundAttempt.Unanswered(WalletProblem.Timeout), attempt)
            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun aSendThatTimesOutInsideIsAnUnconfirmedSend() =
        runBlocking<Unit> {
            chain.onSend = { timeOut() }

            val attempt = refund()

            assertEquals(
                RefundAttempt.NotAccepted(transactionSignature(SIGNED).base58, SendFailure.Unconfirmed),
                attempt,
            )
        }

    @Test
    fun aSearchThatTimesOutInsideBeforeSigningIsAHistoryNotChecked() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Failed) }
            refund()
            flow.reportSent(only().id)
            onFind = { timeOut() }
            val before = wallet.asked

            val attempt = refund(1u, shown = seen())

            assertNotNull(attempt)
            assertEquals(before, wallet.asked)
        }

    @Test
    fun ourOwnCancellationWhileSendingStillEndsTheAttempt() =
        runBlocking<Unit> {
            val sending = CompletableDeferred<Unit>()
            chain.onSend = {
                sending.complete(Unit)
                awaitCancellation()
            }
            var answered: RefundAttempt? = null
            val attempt = async { answered = refund() }
            sending.await()

            attempt.cancelAndJoin()

            assertEquals(null, answered)
            assertEquals(RefundState.Signed, only().state)
        }
}
