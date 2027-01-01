package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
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
import kotlin.test.assertTrue

private const val UNITS = 4_000_000uL

/** Equal refunds, one of them with a damaged signature: the returned sum is never counted short. */
@RunWith(RobolectricTestRunner::class)
internal class RefundAmbiguityTest : RefundFlowFixture() {
    private val key = TransferKey(PAY1, WALLET)

    /** The open one beside the damaged landed one: as the store holds it before a search. */
    private enum class Other(
        val state: RefundState,
        val signature: String? = null,
        val verified: Boolean = false,
    ) {
        Unsigned(RefundState.Undetermined),
        SentByTheWallet(RefundState.Signed, sig("bbb").base58),
        SignedAndDamaged(RefundState.Signed, "junk", verified = true),
        InTheWallet(RefundState.Signing),
        Dismissed(RefundState.Dismissed),
    }

    private fun record(
        id: String,
        state: RefundState,
        signature: String? = null,
        verified: Boolean = false,
        age: Long = 0,
        transfer: TransferKey = key,
    ) = RefundRecord(
        id,
        "o1",
        transfer,
        PAYER,
        usdc(UNITS),
        LAST_VALID,
        START - Duration.ofSeconds(age),
        state,
        signature,
        verified = verified,
    )

    private fun serve(vararg names: String) {
        search =
            if (names.isEmpty()) {
                RefundSearch.NothingSeen(null)
            } else {
                RefundSearch.Found(names.map { SentRefund(sig(it), Confirmation.Finalized, 1, null) }, null)
            }
    }

    private suspend fun read() {
        repeat(2) {
            clock.advance(Duration.ofMinutes(10))
            flow.resolve()
        }
    }

    private suspend fun empty() {
        database.corrupt("DELETE FROM refunds")
        flow = newFlow()
    }

    private suspend fun landed() = store.all().filter { it.state == RefundState.Landed }

    // "aaa" is the damaged record's own transaction, "bbb" the other refund's. Both were sent.
    @Test
    fun everyCombinationCountsBothRefunds() =
        runBlocking<Unit> {
            val served = listOf(listOf("aaa"), listOf("bbb"), listOf("aaa", "bbb"), listOf("bbb", "aaa"))
            for (other in Other.entries) {
                for (first in served) {
                    for (age in listOf(-60L, 60L)) {
                        empty()
                        outcome = TransactionOutcome.StillPossible
                        store.add(record("r1", RefundState.Landed, "junk"))
                        store.add(record("r2", other.state, other.signature, other.verified, age))
                        val case = "$other $first $age"

                        serve(*first.toTypedArray())
                        read()
                        if (other == Other.Dismissed) refund(1u)
                        // The chain lets the person close it: whatever the search left open.
                        outcome = TransactionOutcome.DidNotLand
                        flow.dismiss("r2")

                        val open = store.all().any { it.state.isOpen }
                        assertTrue(store.all().settled(key) >= 2u * UNITS || open, "$case: ${store.all().settled(key)}")

                        // The node serves everything again: the sum is exact, one record for each.
                        serve("bbb", "aaa")
                        read()
                        if (!open) refund(1u)
                        assertEquals(2u * UNITS, store.all().settled(key), case)
                        assertEquals(2, landed().mapNotNull { it.signature }.toSet().size, case)
                    }
                }
            }
        }

    @Test
    fun severalDamagedRecordsEachTakeOneAndNoneIsLost() =
        runBlocking<Unit> {
            for (names in listOf(listOf("aaa"), listOf("aaa", "bbb"), listOf("bbb", "aaa"))) {
                empty()
                store.add(record("r1", RefundState.Landed, "junk"))
                store.add(record("r2", RefundState.Landed, "junk", age = 60))
                wallet.answer = { SignResult.NotSigned(WalletProblem.Refused) }

                serve(*names.toTypedArray())
                flow.send(order(), transfer(), usdc(1u), null, seen())

                assertEquals(2u * UNITS, store.all().settled(key), "$names")
                assertEquals(names.size, landed().mapNotNull { it.signature }.size, "$names")
            }
        }

    // Its payment is unreadable, so the equal transaction may be its own: the damaged landed one leaves it.
    @Test
    fun anOpenRecordThatNamesNoPaymentIsNotOverlooked() =
        runBlocking<Unit> {
            // Apart from the ids given above.
            ids = 10
            store.add(record("r1", RefundState.Landed, "junk"))
            store.add(record("r2", RefundState.Undetermined, transfer = TransferKey("junk", WALLET)))
            wallet.answer = { SignResult.NotSigned(WalletProblem.Refused) }

            serve("bbb")
            flow.send(order(), transfer(), usdc(1u), null, seen(), acceptDamaged = true)

            assertEquals(2u * UNITS, store.all().settled(key))
        }

    @Test
    fun anAppSignedRefundThatLostItsSignatureIsStillLookedForByItself() =
        runBlocking<Unit> {
            store.add(record("r1", RefundState.Signed, "junk", verified = true))

            serve("bbb")
            read()

            assertEquals(RefundState.Landed, store.all().single().state)
            assertEquals(sig("bbb").base58, store.all().single().signature)
        }

    @Test
    fun aDamagedRecordAsksWhetherItLandedOrWasStated() =
        runBlocking<Unit> {
            for (state in listOf(RefundState.Landed, RefundState.Reported)) {
                empty()
                store.add(record("r1", state, transfer = TransferKey("junk", WALLET)))

                assertEquals(RefundAttempt.Damaged, refund(1u), "$state")
                assertEquals(0, wallet.asked)
            }
        }
}
