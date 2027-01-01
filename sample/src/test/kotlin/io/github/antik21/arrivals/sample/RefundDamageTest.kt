package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.refund.UnfinishedRead
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.DismissAnswer
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.ReportAnswer
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A read the node broke off, and records whose text is no longer a signature. */
@RunWith(RobolectricTestRunner::class)
internal class RefundDamageTest : RefundFlowFixture() {
    private val down = UnfinishedRead(null, RpcException.Unreachable("down"))

    private suspend fun dismissible() {
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        refund()
        outcome = TransactionOutcome.DidNotLand
    }

    private fun notes() = flow.notes.value["r1"].orEmpty()

    @Test
    fun aReadTheNodeBrokeOffIsNotAbsence() =
        runBlocking<Unit> {
            dismissible()
            search = RefundSearch.NothingSeen(down)

            assertEquals(DismissAnswer.Unreachable, flow.dismiss("r1"))
            assertEquals(ReportAnswer.Unreachable, flow.reportSent("r1"))

            assertEquals(RefundState.Undetermined, only().state)
            assertTrue(RefundNote.Offline in notes())
        }

    @Test
    fun whatABrokenReadDidShowStillCounts() =
        runBlocking<Unit> {
            dismissible()
            search = RefundSearch.Found(listOf(SentRefund(sig("seen"), Confirmation.Finalized, 1, null)), down)

            // The first pass only learns that the blockhash is dead; the history is read on the next.
            flow.resolve()
            flow.resolve()

            assertEquals(RefundState.Landed, only().state)
            assertEquals(sig("seen").base58, only().signature)
        }

    @Test
    fun aDamagedOwnSignatureLeavesTheRefundForThePerson() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("mine").base58) }
            refund()
            database.corrupt("UPDATE refunds SET signature = 'junk'")

            flow.resolve()

            assertNull(only().signature)
            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun aDamagedTransferSignatureIsUnreadAndNothingCrashes() =
        runBlocking<Unit> {
            dismissible()
            database.corrupt("UPDATE refunds SET transferSignature = 'junk'")

            // The first pass only learns that the blockhash is dead; the history is read on the next.
            flow.resolve()
            flow.resolve()

            assertTrue(searched.isEmpty())
            assertEquals(RefundState.Undetermined, only().state)
            assertTrue(RefundNote.HistoryUnread in notes())
        }

    @Test
    fun aLandedRefundWithADamagedSignatureIsCountedOnce() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("mine").base58) }
            refund(4_000_000u)
            outcome = TransactionOutcome.Landed
            flow.resolve()
            database.corrupt("UPDATE refunds SET signature = 'junk'")
            search = RefundSearch.Found(listOf(SentRefund(sig("mine"), Confirmation.Finalized, 1, null)), null)

            refund(6_000_000u)

            assertEquals(4_000_000uL, chain.refunded.last())
            assertEquals(1, store.all().count { it.state == RefundState.Landed })
            assertEquals(sig("mine").base58, store.all().first { it.state == RefundState.Landed }.signature)
        }

    @Test
    fun aDamagedTransferSignatureDoesNotLetASecondRefundBeSigned() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("mine").base58) }
            refund()
            database.corrupt("UPDATE refunds SET transferSignature = 'junk'")

            refund()
            flow.send(order(), transfer(), usdc(10_000_000u), null, seen(), unchecked = true)

            assertEquals(1, wallet.asked)
        }
}
