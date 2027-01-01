package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.DismissAnswer
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundChain
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundRecovery
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.SendFailure
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A killed process is a new flow over the database reopened from its file. */
@RunWith(RobolectricTestRunner::class)
internal class RefundFlowTest : RefundFlowFixture() {
    @Test
    fun theIntentIsStoredBeforeTheWalletAndTheSignatureBeforeSending() =
        runBlocking<Unit> {
            wallet.answer = {
                assertEquals(RefundState.Signing, only().state)
                assertEquals(LAST_VALID, only().lastValidBlockHeight)
                SignResult.Signed(SIGNED)
            }
            chain.onSend = {
                assertEquals(RefundState.Signed, only().state)
                assertEquals(transactionSignature(SIGNED).base58, only().signature)
                assertContentEquals(SIGNED, only().signed)
            }

            assertEquals(RefundAttempt.Sent(transactionSignature(SIGNED).base58), refund())
            assertEquals(1, chain.sent.size)
            assertNoSecondRefund()
        }

    @Test
    fun aDoubleTapOpensTheWalletOnce() =
        runBlocking<Unit> {
            val answer = CompletableDeferred<SignResult>()
            wallet.answer = { answer.await() }
            val first = async { refund() }
            while (wallet.asked == 0) yield()

            assertEquals(RefundAttempt.Busy, refund())
            // Nothing may judge a record while its wallet session is alive.
            flow.resolve()
            assertEquals(RefundState.Signing, only().state)
            answer.complete(SignResult.Signed(SIGNED))
            first.await()
            assertEquals(1, wallet.asked)
            assertEquals(1, chain.sent.size)
        }

    @Test
    fun killedWithTheWalletOpenStaysUndeterminedUntilThePersonSays() =
        runBlocking<Unit> {
            wallet.answer = { CompletableDeferred<SignResult>().await() }
            val session = async { refund() }
            while (wallet.asked == 0) yield()
            session.cancelAndJoin()
            killProcess()
            wallet.answer = { SignResult.Signed(SIGNED) }

            flow.resolve()

            assertEquals(RefundState.Undetermined, only().state)
            assertNull(only().signature)
            assertNoSecondRefund()
            assertEquals(DismissAnswer.StillPossible, flow.dismiss(only().id))
            assertEquals(RefundState.Undetermined, only().state)

            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            assertTrue(only().expired)
            assertEquals(DismissAnswer.Closed, flow.dismiss(only().id))
            assertEquals(RefundState.Dismissed, only().state)
            assertEquals(RefundAttempt.Sent(transactionSignature(SIGNED).base58), refund())
        }

    @Test
    fun killedBetweenTheSignatureAndTheSendSendsTheSameBytes() =
        runBlocking<Unit> {
            chain.onSend = { throw IllegalStateException("process dies") }
            runCatching { refund() }
            chain.onSend = {}
            killProcess()

            flow.resolve()

            assertEquals(RefundState.Signed, only().state)
            assertContentEquals(SIGNED, chain.sent.single())
            assertEquals(transactionSignature(SIGNED).base58 to LAST_VALID, asked.last())
            assertNoSecondRefund()
        }

    @Test
    fun killedAfterTheSendTakesWhatTheChainSays() =
        runBlocking<Unit> {
            refund()
            killProcess()
            outcome = null
            flow.resolve()
            assertEquals(RefundState.Signed, only().state)
            assertNoSecondRefund()

            outcome = TransactionOutcome.Landed
            flow.resolve()

            assertEquals(RefundState.Landed, only().state)
            assertEquals(RefundAttempt.AlreadyOpen, refund(1u), "a landed refund leaves nothing")
            assertEquals(1, wallet.asked)
        }

    @Test
    fun onlyAProvenLossAllowsAnotherRefund() =
        runBlocking<Unit> {
            refund()
            for (answer in listOf(TransactionOutcome.StillPossible, TransactionOutcome.Undetermined)) {
                outcome = answer
                flow.resolve()
                assertNoSecondRefund()
            }
            assertEquals(RefundState.Undetermined, only().state)

            outcome = TransactionOutcome.DidNotLand
            flow.resolve()

            assertEquals(RefundState.Void, only().state)
            assertEquals(RefundAttempt.Sent(transactionSignature(SIGNED).base58), refund())
        }

    @Test
    fun aRefundFinalizedAsFailedMayBeMadeAgain() =
        runBlocking<Unit> {
            refund()
            outcome = TransactionOutcome.Failed
            flow.resolve()

            assertEquals(RefundState.Failed, only().state)
            assertEquals(RefundAttempt.Sent(transactionSignature(SIGNED).base58), refund())
        }

    @Test
    fun whatTheWalletSentItselfIsNeverProvenLost() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("walletSignature").base58) }
            assertEquals(RefundAttempt.Sent(sig("walletSignature").base58), refund())
            assertEquals(sig("walletSignature").base58, only().signature)
            assertEquals(0, chain.sent.size)

            // It may have replaced the blockhash, so the last valid height says nothing.
            outcome = TransactionOutcome.DidNotLand
            flow.resolve()

            assertEquals(RefundState.Undetermined, only().state)
            assertNoSecondRefund()
            outcome = TransactionOutcome.Landed
            flow.resolve()
            assertEquals(RefundState.Landed, only().state)
        }

    @Test
    fun noAnswerAfterAskingStaysOpen() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            assertEquals(RefundAttempt.Unanswered(WalletProblem.Timeout), refund())
            assertEquals(RefundState.Undetermined, only().state)
            flow.resolve()
            assertNoSecondRefund()
        }

    @Test
    fun aRefusalClosesTheIntent() =
        runBlocking<Unit> {
            for (problem in listOf(WalletProblem.Refused, WalletProblem.NoWallet, WalletProblem.WrongAccount)) {
                wallet.answer = { SignResult.NotSigned(problem) }
                assertEquals(RefundAttempt.Refused(problem), refund())
            }
            assertEquals(List(3) { RefundState.Void }, store.all().map { it.state })
            assertEquals(0, chain.sent.size)
        }

    @Test
    fun aChangedTransactionIsNotSent() =
        runBlocking<Unit> {
            val changed = SIGNED.copyOf().also { it[it.lastIndex] = 1 }
            wallet.answer = { SignResult.Signed(changed) }

            assertEquals(RefundAttempt.ChangedByWallet, refund())

            assertEquals(0, chain.sent.size)
            assertEquals(RefundState.Undetermined, only().state)
            outcome = TransactionOutcome.DidNotLand
            flow.resolve()
            assertEquals(RefundState.Undetermined, only().state)
            assertNoSecondRefund()
        }

    @Test
    fun aLostSendIsRetriedWithTheSameBytesOnly() =
        runBlocking<Unit> {
            chain.sendFails = true
            assertEquals(
                RefundAttempt.NotAccepted(transactionSignature(SIGNED).base58, SendFailure.Unconfirmed),
                refund(),
            )
            chain.sendFails = false

            flow.resolve()

            assertEquals(2, chain.sent.size)
            assertContentEquals(chain.sent[0], chain.sent[1])
            assertEquals(1, wallet.asked)
            assertNoSecondRefund()
        }

    @Test
    fun withoutANodeNothingIsRecorded() =
        runBlocking<Unit> {
            chain.down = true
            assertEquals(RefundAttempt.NodeUnavailable, refund())
            assertEquals(emptyList(), store.all())
            assertEquals(0, wallet.asked)
        }

    @Test
    fun aRefundSeenDifferentlyFromTheStoreIsNotBuilt() =
        runBlocking<Unit> {
            refund(2_000_000u)
            outcome = TransactionOutcome.Landed
            flow.resolve()

            assertEquals(RefundAttempt.Outdated, refund(2_000_000u, shown = ""))
            assertEquals(1, wallet.asked)
            assertEquals(1, chain.builds)
            assertEquals(RefundAttempt.Sent(transactionSignature(SIGNED).base58), refund(8_000_000u))
            assertEquals(listOf<ULong>(0u, 2_000_000u), chain.refunded)
        }
}
