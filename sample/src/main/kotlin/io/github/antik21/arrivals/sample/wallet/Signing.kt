package io.github.antik21.arrivals.sample.wallet

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem

private const val SIGN_ONLY = "solana:signTransactions"
private const val METHOD_NOT_FOUND = -32601

// MWA 1.x has no feature list, and there signing only is the mandatory method. The library turns its flags
// into names without a namespace, or into an empty list, which a 2.0 wallet with no extras also gives.
private fun List<String>.allowSigningOnly() = SIGN_ONLY in this || none { ':' in it }

/** One authorized wallet session, as signing needs it. */
internal interface SigningSession {
    val accounts: List<ByteArray>

    /** The wallet's optional features, as the client library reports them. */
    suspend fun features(): List<String>

    suspend fun signOnly(transaction: ByteArray): ByteArray?

    /** The signature of what the wallet signed and sent. */
    suspend fun signAndSend(transaction: ByteArray): ByteArray?
}

/** Every decision about a signature request; [transact] opens the wallet. */
internal suspend fun signWith(
    transaction: ByteArray,
    account: ByteArray,
    transact: suspend (suspend (SigningSession) -> Unit) -> TransactionResult<Unit>,
): SignResult {
    var asked = false
    // Kept apart from the session's own result: closing the session can fail after the answer arrived.
    var answer: SignResult? = null
    val result =
        attempt {
            transact { session ->
                if (session.accounts.none { it.contentEquals(account) }) {
                    answer = SignResult.NotSigned(WalletProblem.WrongAccount)
                    return@transact
                }
                val features = session.features()
                asked = true
                answer =
                    if (features.allowSigningOnly()) {
                        try {
                            session.signOnly(transaction)?.let { SignResult.Signed(it) }
                        } catch (e: Exception) {
                            // A 2.0 wallet without the method: nothing was signed, sending is what it has.
                            if (SIGN_ONLY in features || e.remoteCode() != METHOD_NOT_FOUND) throw e
                            session.sendAnswer(transaction)
                        }
                    } else {
                        session.sendAnswer(transaction)
                    }
            }
        }
    return answer ?: signFailure(problemOf(result, asked), result, asked)
}

internal suspend fun <T> attempt(block: suspend () -> TransactionResult<T>): TransactionResult<T> =
    try {
        block()
    } catch (e: Exception) {
        // Closing the session can throw past the library's own handling.
        TransactionResult.Failure("Wallet session failed", e)
    }

private suspend fun SigningSession.sendAnswer(transaction: ByteArray): SignResult? =
    signAndSend(transaction)?.let { SignResult.Sent(signatureText(it)) }
