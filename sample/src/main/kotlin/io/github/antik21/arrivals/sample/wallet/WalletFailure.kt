package io.github.antik21.arrivals.sample.wallet

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.mobilewalletadapter.clientlib.protocol.JsonRpc20Client
import com.solana.mobilewalletadapter.common.ProtocolContract
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException

private const val METHOD_NOT_FOUND = -32601

internal fun Throwable.remoteCode(): Int? =
    (((this as? ExecutionException)?.cause ?: this) as? JsonRpc20Client.JsonRpc20RemoteException)?.code

// The library wraps what the wallet answered in an ExecutionException on some paths and not on others.
private fun TransactionResult<*>.cause(): Throwable? {
    val failure = this as? TransactionResult.Failure ?: return null
    return (failure.e as? ExecutionException)?.cause ?: failure.e
}

internal fun TransactionResult<*>.remoteCode(): Int? = cause()?.remoteCode()

internal fun problemOf(
    result: TransactionResult<*>,
    asked: Boolean,
): WalletProblem {
    if (result is TransactionResult.NoWalletFound) return WalletProblem.NoWallet
    val code = result.remoteCode()
    val cause = result.cause()
    return when {
        code == ProtocolContract.ERROR_NOT_SIGNED -> WalletProblem.Refused

        code == ProtocolContract.ERROR_AUTHORIZATION_FAILED -> WalletProblem.Refused

        cause is TimeoutException -> WalletProblem.Timeout

        // Before anything was asked, a cancelled session is the person leaving the wallet.
        cause is CancellationException && !asked -> WalletProblem.Refused

        else -> WalletProblem.Failed
    }
}

/** "Not signed" only when nothing was asked or the wallet said so; anything else may have been signed. */
internal fun signFailure(
    problem: WalletProblem,
    result: TransactionResult<*>,
    asked: Boolean,
): SignResult {
    val declined =
        result.remoteCode() in
            listOf(
                ProtocolContract.ERROR_NOT_SIGNED,
                ProtocolContract.ERROR_AUTHORIZATION_FAILED,
                ProtocolContract.ERROR_INVALID_PAYLOADS,
                ProtocolContract.ERROR_TOO_MANY_PAYLOADS,
                METHOD_NOT_FOUND,
            )
    return if (!asked || declined) SignResult.NotSigned(problem) else SignResult.Unanswered(problem)
}

/** Base58 of a bare signature, framed as a one-signature transaction for the library's encoder. */
internal fun signatureText(signature: ByteArray): String =
    transactionSignature(byteArrayOf(1) + signature + byteArrayOf(0)).base58
