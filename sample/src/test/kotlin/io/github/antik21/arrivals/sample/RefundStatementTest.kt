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

/** What a person says about a refund, and what the chain says to that. */
@RunWith(RobolectricTestRunner::class)
internal class RefundStatementTest : RefundFlowFixture() {
    @Test
    fun onlyAnUndeterminedRefundCanBeSpokenFor() =
        runBlocking<Unit> {
            refund()
            outcome = TransactionOutcome.DidNotLand
            flow.dismiss(only().id)
            flow.reportSent(only().id)

            assertEquals(RefundState.Signed, only().state)
        }

    @Test
    fun aDismissalAsksTheChainFirst() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent("walletSignature") }
            refund()
            outcome = null
            flow.resolve()
            store.markUndetermined(only().id)
            assertEquals(DismissAnswer.Unreachable, flow.dismiss(only().id))
            for (alive in listOf(TransactionOutcome.StillPossible)) {
                outcome = alive
                assertEquals(DismissAnswer.StillPossible, flow.dismiss(only().id))
                assertEquals(RefundState.Undetermined, only().state)
            }

            outcome = TransactionOutcome.Landed
            assertEquals(DismissAnswer.Landed, flow.dismiss(only().id))
            assertEquals(RefundState.Landed, only().state)
        }

    @Test
    fun whatThePersonFoundSentIsNotRefundedAgain() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
            refund()

            flow.reportSent(only().id)

            assertEquals(RefundState.Reported, only().state)
            assertEquals(RefundAttempt.AlreadyOpen, refund(1u, seen = 10_000_000u))
            assertEquals(1, wallet.asked)
        }

    @Test
    fun whatTheChainDoesNotHaveIsNotTakenAsFound() =
        runBlocking<Unit> {
            changedByTheWallet()
            for (answer in listOf(TransactionOutcome.DidNotLand, TransactionOutcome.Failed)) {
                outcome = answer
                flow.reportSent("r1")
                assertTrue(only().state != RefundState.Reported, "$answer")
            }
        }

    @Test
    fun whatWasTakenAsFoundIsCorrectedByTheChain() =
        runBlocking<Unit> {
            changedByTheWallet()
            flow.reportSent("r1")
            assertEquals(RefundState.Reported, only().state)
            outcome = TransactionOutcome.DidNotLand

            flow.resolve()

            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun whatWasTakenAsNotSentIsCorrectedByTheChain() =
        runBlocking<Unit> {
            changedByTheWallet()
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            flow.dismiss("r1")
            assertEquals(RefundState.Dismissed, only().state)
            outcome = TransactionOutcome.Landed

            flow.resolve()

            assertEquals(RefundState.Landed, only().state)
        }

    @Test
    fun aLaggingNodeDoesNotCloseAsNotSent() =
        runBlocking<Unit> {
            changedByTheWallet()
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            outcome = TransactionOutcome.StillPossible

            assertEquals(DismissAnswer.StillPossible, flow.dismiss("r1"))
            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun theReferenceOfAnyOrderIsNotAWallet() =
        runBlocking<Unit> {
            others = listOf(order(id = "o2", reference = PAYER))

            assertTrue(refund() is RefundAttempt.AddressRequired)

            assertEquals(0, wallet.asked)
            assertEquals(emptyList(), store.all())
        }
}
