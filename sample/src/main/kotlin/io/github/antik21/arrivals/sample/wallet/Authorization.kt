package io.github.antik21.arrivals.sample.wallet

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.mobilewalletadapter.common.ProtocolContract

/** One wallet adapter; it holds its authorization token, in memory only. */
internal interface WalletLink {
    val authorized: Boolean

    suspend fun transact(use: suspend (SigningSession) -> Unit): TransactionResult<Unit>
}

/** Keeps one link, and so one authorization, while the process lives. */
internal class KeptAuthorization(
    private val open: () -> WalletLink,
) {
    private var link: WalletLink? = null
    private var accounts = emptyList<ByteArray>()

    fun forget() {
        link = null
        accounts = emptyList()
    }

    /** A token for other accounts would not let the person choose this one. */
    fun keepFor(account: ByteArray) {
        if (accounts.none { it.contentEquals(account) }) forget()
    }

    suspend fun transact(use: suspend (SigningSession) -> Unit): TransactionResult<Unit> {
        val reused = link?.authorized == true
        var entered = false
        val watched: suspend (SigningSession) -> Unit = { session ->
            entered = true
            accounts = session.accounts
            use(session)
        }
        var result = current().transact(watched)
        if (result.remoteCode() != ProtocolContract.ERROR_AUTHORIZATION_FAILED) return result
        forget()
        // Refused before anything was asked: the token was stale, so authorize once from the start.
        if (reused && !entered) result = current().transact(watched)
        return result
    }

    private fun current(): WalletLink = link ?: open().also { link = it }
}
