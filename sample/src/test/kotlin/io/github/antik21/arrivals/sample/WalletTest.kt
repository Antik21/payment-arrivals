package io.github.antik21.arrivals.sample

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.isSignedCopy
import io.github.antik21.arrivals.sample.wallet.problemOf
import io.github.antik21.arrivals.sample.wallet.signFailure
import io.github.antik21.arrivals.sample.wallet.signatureText
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WalletTest {
    private fun failure(e: Exception) = TransactionResult.Failure<Unit>("", e)

    private fun sign(
        result: TransactionResult<Unit>,
        asked: Boolean,
    ) = signFailure(problemOf(result, asked), result, asked)

    @Test
    fun silenceAfterAskingIsNeverTakenForARefusal() {
        val timeout = failure(ExecutionException(TimeoutException()))
        assertEquals(SignResult.Unanswered(WalletProblem.Timeout), sign(timeout, asked = true))
        assertEquals(SignResult.NotSigned(WalletProblem.Timeout), sign(timeout, asked = false))
        assertEquals(SignResult.Unanswered(WalletProblem.Failed), sign(failure(RuntimeException()), asked = true))
        assertEquals(
            SignResult.NotSigned(WalletProblem.NoWallet),
            sign(TransactionResult.NoWalletFound(""), asked = false),
        )
    }

    @Test
    fun onlyTheBuiltTransactionWithItsSignatureIsAccepted() {
        val built = byteArrayOf(1) + ByteArray(64) + byteArrayOf(2, 3)
        val signed = byteArrayOf(1) + ByteArray(64) { 7 } + byteArrayOf(2, 3)

        assertTrue(isSignedCopy(built, signed))
        assertFalse(isSignedCopy(built, built))
        assertFalse(isSignedCopy(built, signed + byteArrayOf(0)))
        for (index in 65 until signed.size) {
            assertFalse(isSignedCopy(built, signed.copyOf().also { it[index]++ }))
        }
        assertFalse(isSignedCopy(byteArrayOf(), byteArrayOf()))
    }

    @Test
    fun aBareSignatureIsWrittenInBase58() {
        assertEquals("1".repeat(63) + "2", signatureText(ByteArray(63) + byteArrayOf(1)))
    }
}
