package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.refund.UnfinishedRead
import io.github.antik21.arrivals.refund.refundMemo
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
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A refund whose signature the app does not have is looked for by its memo. Finding nothing proves nothing. */
@RunWith(RobolectricTestRunner::class)
internal class RefundSearchTest : RefundFlowFixture() {
    private fun sent(
        signature: String,
        confirmation: Confirmation = Confirmation.Finalized,
    ) = SentRefund(sig(signature), confirmation, 1, null)

    private fun found(
        vararg refunds: SentRefund,
        unfinished: UnfinishedRead? = null,
    ) = RefundSearch.Found(refunds.toList(), unfinished)

    private val partRead = RefundSearch.NothingSeen(UnfinishedRead("older", null))

    private suspend fun unanswered(units: ULong = 10_000_000u) {
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        refund(units)
    }

    /** Undetermined, with the chain ready to hear "it was not sent". */
    private suspend fun dismissible() {
        unanswered()
        outcome = TransactionOutcome.DidNotLand
    }

    private fun notes() = flow.notes.value["r1"].orEmpty()

    @Test
    fun aFinalizedRefundFoundClosesTheRecord() =
        runBlocking<Unit> {
            unanswered()
            search = found(sent("seen"))

            flow.resolve()

            assertEquals(RefundState.Landed, only().state)
            assertEquals(sig("seen").base58, only().signature)
            val query = searched.single()
            assertEquals(refundMemo(order(), sig("pay1")), query.memo)
            assertEquals(WALLET, query.sender)
            assertEquals(PAYER, query.destination)
            assertEquals(usdc(10_000_000u), query.amount)
            assertEquals(only().createdAt, query.notBefore)
        }

    @Test
    fun otherRecordsOfTheOrderAreNotFoundAgain() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("first").base58) }
            refund(2_000_000u)
            outcome = TransactionOutcome.Landed
            flow.resolve()
            searched.clear()
            unanswered2()

            flow.resolve()

            assertEquals(setOf(sig("first")), searched.single().earlierRefunds)
        }

    private suspend fun unanswered2() {
        wallet.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        outcome = TransactionOutcome.StillPossible
        refund(2_000_000u)
    }

    @Test
    fun aRefundThatIsNotFinalKeepsTheRecordOpenAndNothingMayBeSaid() =
        runBlocking<Unit> {
            dismissible()
            search = found(sent("seen", Confirmation.Confirmed))

            flow.resolve()

            assertEquals(DismissAnswer.Pending, flow.dismiss("r1"))
            assertEquals(ReportAnswer.Pending, flow.reportSent("r1"))
            assertEquals(RefundState.Undetermined, only().state)
            assertTrue(RefundNote.SeenNotFinal in notes())
        }

    @Test
    fun everyMatchIsMoneyThatLeft() =
        runBlocking<Unit> {
            unanswered(2_000_000u)
            search = found(sent("newer"), sent("older"))

            flow.resolve()

            val records = store.all()
            assertEquals(
                listOf(sig("newer").base58, sig("older").base58),
                records.map { it.signature.orEmpty() }.sorted(),
            )
            assertEquals(listOf(RefundState.Landed, RefundState.Landed), records.map { it.state })
        }

    @Test
    fun theSearchComesBeforeADismissal() =
        runBlocking<Unit> {
            dismissible()
            flow.resolve()
            search = found(sent("late"))

            assertEquals(DismissAnswer.Landed, flow.dismiss("r1"))

            assertEquals(RefundState.Landed, only().state)
        }

    @Test
    fun theSearchComesBeforeAReportIsTaken() =
        runBlocking<Unit> {
            unanswered()
            flow.resolve()
            search = found(sent("late"))

            assertEquals(ReportAnswer.Taken, flow.reportSent("r1"))

            assertEquals(RefundState.Landed, only().state)
            assertEquals(sig("late").base58, only().signature)
        }

    @Test
    fun withoutTheSearchNothingIsClosed() =
        runBlocking<Unit> {
            dismissible()
            flow.resolve()
            search = null

            assertEquals(DismissAnswer.Unreachable, flow.dismiss("r1"))
            assertEquals(ReportAnswer.Unreachable, flow.reportSent("r1"))

            assertEquals(RefundState.Undetermined, only().state)
            assertTrue(RefundNote.Offline in notes())
        }

    @Test
    fun seeingNothingClosesNothingByItself() =
        runBlocking<Unit> {
            dismissible()

            repeat(3) {
                flow.resolve()
                clock.advance(Duration.ofHours(1))
            }

            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun aHistoryNotReadCompletelyIsSaidBeforeAStatementIsTaken() =
        runBlocking<Unit> {
            dismissible()
            search = partRead

            assertEquals(DismissAnswer.Incomplete, flow.dismiss("r1"))
            assertEquals(RefundState.Undetermined, only().state)
            assertTrue(RefundNote.HistoryUnread in notes())

            assertEquals(DismissAnswer.Closed, flow.dismiss("r1"))
        }

    @Test
    fun anUnfinishedReadGoesOnWhereItStopped() =
        runBlocking<Unit> {
            unanswered()
            search = partRead
            flow.resolve()
            clock.advance(Duration.ofMinutes(1))

            flow.resolve()

            assertEquals(listOf(null, "older"), resumed)
        }

    @Test
    fun theNodeIsNotSearchedAtEveryPoll() =
        runBlocking<Unit> {
            unanswered()

            suspend fun polls(seconds: Int): Int {
                val before = searched.size
                repeat(seconds / 4) {
                    flow.resolve()
                    clock.advance(Duration.ofSeconds(4))
                }
                return searched.size - before
            }

            assertEquals(4, polls(120))
            clock.advance(Duration.ofMinutes(10))
            assertEquals(1, polls(280))
        }

    @Test
    fun aNodeStuckForTooLongIsSaidToBeUnavailable() =
        runBlocking<Unit> {
            unanswered()
            flow.resolve()
            assertTrue(RefundNote.Offline !in notes())
            clock.advance(Duration.ofMinutes(6))

            flow.resolve()

            assertTrue(RefundNote.Offline in notes())
            assertEquals(DismissAnswer.Unreachable, flow.dismiss("r1"))
            assertEquals(RefundState.Undetermined, only().state)
        }

    @Test
    fun aFailedSignatureOfTheWalletDoesNotHideARefundItSentInstead() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("failed").base58) }
            refund()
            outcome = TransactionOutcome.Failed
            search = found(sent("other"))

            flow.resolve()

            assertEquals(RefundState.Landed, only().state)
            assertEquals(sig("other").base58, only().signature)
            assertNull(store.all().getOrNull(1))
        }

    @Test
    fun aFastPhoneClockDoesNotHideOurOwnRefund() =
        runBlocking<Unit> {
            observed = listOf(transfer().copy(blockTime = START))
            clock.advance(Duration.ofHours(1))
            unanswered()

            flow.resolve()

            assertEquals(START, searched.single().notBefore)
        }

    @Test
    fun withoutABlockTimeTheWholeHistoryIsAskedFor() =
        runBlocking<Unit> {
            observed = listOf(transfer().copy(blockTime = null))
            unanswered()

            flow.resolve()

            assertEquals(Instant.EPOCH, searched.single().notBefore)
        }

    @Test
    fun anUndeterminedRefundIsStillAskedAboutButSlowly() =
        runBlocking<Unit> {
            wallet.answer = { SignResult.Sent(sig("late").base58) }
            refund()
            outcome = TransactionOutcome.Undetermined
            flow.resolve()
            asked.clear()

            repeat(30) {
                clock.advance(Duration.ofSeconds(4))
                flow.resolve()
            }
            assertEquals(2, asked.size)

            outcome = TransactionOutcome.Landed
            clock.advance(Duration.ofMinutes(1))
            flow.resolve()
            assertEquals(RefundState.Landed, only().state)
        }

    @Test
    fun aResumedReadDoesNotCountAsTheWholeHistory() =
        runBlocking<Unit> {
            unanswered()
            search = partRead
            flow.resolve()
            search = RefundSearch.NothingSeen(null)
            clock.advance(Duration.ofMinutes(1))

            flow.resolve()

            assertTrue(RefundNote.HistoryUnread in notes())
        }
}
