package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.transactionSignature
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException

/** What happens to a reserved refund: the wallet signs, and the bytes are stored before they are sent. */
internal class RefundSigning(
    private val store: RefundStore,
    private val chain: RefundChain,
    private val wallet: Wallet,
) {
    suspend fun signAndSend(
        id: String,
        built: RefundTransaction,
        account: Address,
    ): RefundAttempt {
        val answer =
            try {
                wallet.sign(built.transaction, account)
            } catch (e: Exception) {
                rethrowOurCancellation(e)
                Faults.report(e)
                val timedOut = e is TimeoutCancellationException
                SignResult.Unanswered(if (timedOut) WalletProblem.Timeout else WalletProblem.Failed)
            }
        return when (answer) {
            is SignResult.Signed -> {
                submit(id, built, answer.transaction)
            }

            is SignResult.Sent -> {
                store.markSigned(id, answer.signature, signed = null, verified = false)
                RefundAttempt.Sent(answer.signature)
            }

            is SignResult.NotSigned -> {
                store.close(id, RefundState.Void)
                RefundAttempt.Refused(answer.problem)
            }

            is SignResult.Unanswered -> {
                store.markUndetermined(id)
                RefundAttempt.Unanswered(answer.problem)
            }
        }
    }

    private suspend fun submit(
        id: String,
        built: RefundTransaction,
        signed: ByteArray,
    ): RefundAttempt {
        if (!isSignedCopy(built.transaction, signed)) {
            store.markUndetermined(id, orElse(null) { transactionSignature(signed).base58 })
            return RefundAttempt.ChangedByWallet
        }
        val signature =
            orElse(null) { transactionSignature(signed).base58 } ?: run {
                store.markUndetermined(id)
                return RefundAttempt.ChangedByWallet
            }
        // Stored before sending: whatever reaches the network can then be asked about.
        val stored =
            answerOrNull { store.markSigned(id, signature, signed, verified = true) }
                ?: return RefundAttempt.NotSaved(signed = true)
        if (!stored) return RefundAttempt.AlreadyOpen
        return try {
            chain.send(signed)
            RefundAttempt.Sent(signature)
        } catch (e: IOException) {
            RefundAttempt.NotAccepted(signature, e.sendFailure(built.createsTokenAccount))
        } catch (e: Exception) {
            // It may have gone out before it broke.
            rethrowOurCancellation(e)
            Faults.report(e)
            RefundAttempt.NotAccepted(signature, SendFailure.Unconfirmed)
        }
    }
}
