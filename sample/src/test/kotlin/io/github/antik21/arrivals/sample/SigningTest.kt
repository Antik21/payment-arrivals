package io.github.antik21.arrivals.sample

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.mobilewalletadapter.clientlib.protocol.JsonRpc20Client
import com.solana.mobilewalletadapter.common.ProtocolContract
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.wallet.SigningSession
import io.github.antik21.arrivals.sample.wallet.signWith
import io.github.antik21.arrivals.sample.wallet.signatureText
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

private const val METHOD_NOT_FOUND = -32601
private const val SIGN_ONLY = "solana:signTransactions"

private val ACCOUNT = ByteArray(32) { 1 }
private val TRANSACTION = byteArrayOf(1, 2, 3)

private class Session(
    private val offered: List<String>,
    override val accounts: List<ByteArray> = listOf(ACCOUNT),
) : SigningSession {
    var onSignOnly: () -> ByteArray? = { byteArrayOf(7) }
    var onSignAndSend: () -> ByteArray? = { ByteArray(64) { 2 } }
    val calls = mutableListOf<String>()

    override suspend fun features() = offered

    override suspend fun signOnly(transaction: ByteArray): ByteArray? {
        assertContentEquals(TRANSACTION, transaction)
        calls += "sign"
        return onSignOnly()
    }

    override suspend fun signAndSend(transaction: ByteArray): ByteArray? {
        calls += "signAndSend"
        return onSignAndSend()
    }
}

/** The library turns a failure inside the session into a result; so does this. */
private suspend fun sign(session: Session) =
    signWith(TRANSACTION, ACCOUNT) { use ->
        try {
            use(session)
            TransactionResult.Failure("closed", IllegalStateException())
        } catch (e: Exception) {
            TransactionResult.Failure("failed", e)
        }
    }

private fun remote(code: Int): Nothing =
    throw ExecutionException(JsonRpc20Client.JsonRpc20RemoteException(code, "", null))

class SigningTest {
    @Test
    fun aWalletThatListsSigningOnlyIsAskedNotToSend() =
        runBlocking<Unit> {
            val session = Session(listOf(SIGN_ONLY))
            assertContentEquals(byteArrayOf(7), (sign(session) as SignResult.Signed).transaction)
            assertEquals(listOf("sign"), session.calls)
        }

    @Test
    fun aCurrentWalletWithoutItSignsAndSends() =
        runBlocking<Unit> {
            val session = Session(listOf("solana:signInWithSolana"))
            assertEquals(SignResult.Sent(signatureText(ByteArray(64) { 2 })), sign(session))
            assertEquals(listOf("signAndSend"), session.calls)
        }

    @Test
    fun aLegacyWalletWithoutFeaturesIsAskedToSignOnly() =
        runBlocking<Unit> {
            // The library's words for the flags of MWA 1.x, or nothing when they were all false.
            for (flags in listOf(listOf("supports_sign_and_send_transactions"), emptyList())) {
                val session = Session(flags)
                sign(session)
                assertEquals(listOf("sign"), session.calls, "$flags")
            }
        }

    @Test
    fun aWalletThatDoesNotKnowSigningOnlyWasNotAskedForASignature() =
        runBlocking<Unit> {
            val session = Session(emptyList()).apply { onSignOnly = { remote(METHOD_NOT_FOUND) } }
            sign(session)
            assertEquals(listOf("sign", "signAndSend"), session.calls)
        }

    @Test
    fun anotherAccountIsNeverAsked() =
        runBlocking<Unit> {
            val session = Session(listOf(SIGN_ONLY), accounts = listOf(ByteArray(32) { 9 }))
            assertEquals(SignResult.NotSigned(WalletProblem.WrongAccount), sign(session))
            assertEquals(emptyList(), session.calls)
        }

    @Test
    fun silenceOrFailureAfterAskingIsUnanswered() =
        runBlocking<Unit> {
            val timeout = Session(listOf(SIGN_ONLY)).apply { onSignOnly = { throw TimeoutException() } }
            assertEquals(SignResult.Unanswered(WalletProblem.Timeout), sign(timeout))
            val empty = Session(listOf(SIGN_ONLY)).apply { onSignOnly = { null } }
            assertEquals(SignResult.Unanswered(WalletProblem.Failed), sign(empty))
            val lost = Session(listOf("solana:x"))
            lost.onSignAndSend = { remote(ProtocolContract.ERROR_NOT_SUBMITTED) }
            assertEquals(SignResult.Unanswered(WalletProblem.Failed), sign(lost))
        }

    @Test
    fun aDeclinedRequestSignedNothing() =
        runBlocking<Unit> {
            val session =
                Session(listOf(SIGN_ONLY)).apply { onSignOnly = { remote(ProtocolContract.ERROR_NOT_SIGNED) } }
            assertEquals(SignResult.NotSigned(WalletProblem.Refused), sign(session))
        }

    @Test
    fun anAnswerSurvivesASessionThatFailsToClose() =
        runBlocking<Unit> {
            val session = Session(listOf(SIGN_ONLY))
            val answer =
                signWith(TRANSACTION, ACCOUNT) { use ->
                    use(session)
                    throw TimeoutException()
                }
            assertContentEquals(byteArrayOf(7), (answer as SignResult.Signed).transaction)
        }
}
