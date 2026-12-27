package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address

enum class WalletProblem { NoWallet, Refused, Timeout, WrongAccount, Failed }

sealed interface ConnectResult {
    data class Connected(
        val address: Address,
    ) : ConnectResult

    data class Problem(
        val problem: WalletProblem,
    ) : ConnectResult
}

sealed interface SignResult {
    /** The wallet signed without sending. */
    class Signed(
        val transaction: ByteArray,
    ) : SignResult

    /** A wallet that cannot only sign has sent it itself. */
    data class Sent(
        val signature: String,
    ) : SignResult

    /** The wallet was not asked to sign, or said that it did not. */
    data class NotSigned(
        val problem: WalletProblem,
    ) : SignResult

    /** The wallet was asked and gave no usable answer: it may hold or have sent a signed transaction. */
    data class Unanswered(
        val problem: WalletProblem,
    ) : SignResult
}

interface Wallet {
    suspend fun connect(): ConnectResult

    /** The receiving address is now [address]: an authorization for another account is dropped. */
    fun addressChosen(address: Address) = Unit

    suspend fun sign(
        transaction: ByteArray,
        account: Address,
    ): SignResult
}
