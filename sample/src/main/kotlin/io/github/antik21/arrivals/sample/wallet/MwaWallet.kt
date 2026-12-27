package io.github.antik21.arrivals.sample.wallet

import android.net.Uri
import androidx.core.net.toUri
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import com.solana.mobilewalletadapter.clientlib.ConnectionIdentity
import com.solana.mobilewalletadapter.clientlib.MobileWalletAdapter
import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.publickey.SolanaPublicKey
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem

/** Mobile Wallet Adapter on devnet. The activity on screen supplies [sender]. */
class MwaWallet internal constructor(
    open: ((() -> ActivityResultSender?) -> WalletLink),
) : Wallet {
    constructor() : this(::mwaLink)

    var sender: ActivityResultSender? = null

    private val authorization = KeptAuthorization { open { sender } }

    override suspend fun connect(): ConnectResult {
        // Connecting is a choice of account, so the person is asked anew.
        authorization.forget()
        var connected: ConnectResult? = null
        val result =
            attempt {
                authorization.transact { session ->
                    val key = session.accounts.firstOrNull()
                    connected = key?.let { ConnectResult.Connected(Address(SolanaPublicKey(it).base58())) }
                }
            }
        return connected ?: ConnectResult.Problem(problemOf(result, asked = false))
    }

    override fun addressChosen(address: Address) = authorization.keepFor(address.bytes())

    override suspend fun sign(
        transaction: ByteArray,
        account: Address,
    ): SignResult {
        // Also what lets the person choose again after the wrong account was authorized.
        authorization.keepFor(account.bytes())
        return signWith(transaction, account.bytes(), authorization::transact)
    }

    private fun Address.bytes() = SolanaPublicKey.from(base58).bytes
}

// The adapter keeps the token it was given and offers it again; a new adapter has none.
private fun mwaLink(sender: () -> ActivityResultSender?): WalletLink {
    val adapter =
        MobileWalletAdapter(
            ConnectionIdentity(
                identityUri = "https://github.com/Antik21/payment-arrivals".toUri(),
                iconUri = Uri.EMPTY,
                identityName = "Payment Arrivals Sample",
            ),
        )
    return object : WalletLink {
        override val authorized get() = adapter.authToken != null

        // `sign_transactions` is deprecated in MWA 2.0, but only it lets the app keep the signature first.
        @Suppress("DEPRECATION")
        override suspend fun transact(use: suspend (SigningSession) -> Unit): TransactionResult<Unit> {
            val activity = checkNotNull(sender()) { "No activity" }
            return adapter.transact(activity) { granted ->
                val operations = this
                use(
                    object : SigningSession {
                        override val accounts = granted.accounts.map { it.publicKey }

                        override suspend fun features() =
                            operations.getCapabilities().supportedOptionalFeatures.toList()

                        override suspend fun signOnly(transaction: ByteArray) =
                            operations.signTransactions(arrayOf(transaction)).signedPayloads.singleOrNull()

                        override suspend fun signAndSend(transaction: ByteArray) =
                            operations.signAndSendTransactions(arrayOf(transaction)).signatures.singleOrNull()
                    },
                )
            }
        }
    }
}
