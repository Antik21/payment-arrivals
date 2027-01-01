package io.github.antik21.arrivals.sample

import android.database.sqlite.SQLiteFullException
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.logic.SendFailure
import io.github.antik21.arrivals.sample.logic.SignResult
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
internal class RefundFaultsTest : RefundFlowFixture() {
    private var full = emptySet<String>()

    private fun fullDisk() {
        wrapStore = { real ->
            object : RefundStore by real {
                override suspend fun reserve(
                    record: RefundRecord,
                    limit: TokenAmount,
                ) = if ("reserve" in full) throw SQLiteFullException("disk") else real.reserve(record, limit)

                override suspend fun markSigned(
                    id: String,
                    signature: String,
                    signed: ByteArray?,
                    verified: Boolean,
                ) = if ("signed" in full) {
                    throw SQLiteFullException("disk")
                } else {
                    real.markSigned(id, signature, signed, verified)
                }
            }
        }
        flow = newFlow()
    }

    @Test
    fun anIntentThatCannotBeStoredNeverReachesTheWallet() =
        runBlocking<Unit> {
            fullDisk()
            full = setOf("reserve")

            assertEquals(RefundAttempt.NotSaved(signed = false), refund())

            assertEquals(0, wallet.asked)
            assertTrue(chain.sent.isEmpty())
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun signedBytesThatCannotBeStoredAreNotSent() =
        runBlocking<Unit> {
            fullDisk()
            full = setOf("signed")

            assertEquals(RefundAttempt.NotSaved(signed = true), refund())

            assertTrue(chain.sent.isEmpty())
            // The record stays open: the wallet has signed, and may have more to say than the app.
            assertEquals(RefundState.Signing, only().state)
            full = emptySet()
            killProcess()
            assertNoSecondRefund()
        }

    @Test
    fun aSendThatThrowsSomethingElseIsNotToldAsAStorageFailure() =
        runBlocking<Unit> {
            chain.onSend = { throw IllegalStateException("transport bug") }

            val attempt = refund()

            assertEquals(
                RefundAttempt.NotAccepted(transactionSignature(SIGNED).base58, SendFailure.Unconfirmed),
                attempt,
            )
        }

    @Test
    fun oneRecordThatBreaksTheCheckDoesNotStopTheOthers() =
        runBlocking<Unit> {
            val second = byteArrayOf(1) + ByteArray(64) { 7 } + byteArrayOf(9, 8, 7)
            val answers = ArrayDeque(listOf(SIGNED, second))
            wallet.answer = { SignResult.Signed(answers.removeFirst()) }
            chain.sendFails = true
            observed = listOf(transfer(), transfer(PAY2))
            refund(1_000_000u)
            flow.send(order(), transfer(PAY2), usdc(1_000_000u), null, seen())
            assertEquals(2, store.all().size)
            val broken = store.all().first().signature
            onOutcome = { if (it == broken) error("broken record") }
            outcome = TransactionOutcome.Landed

            flow.resolve()

            assertEquals(1, store.all().count { it.state == RefundState.Landed })
        }
}
