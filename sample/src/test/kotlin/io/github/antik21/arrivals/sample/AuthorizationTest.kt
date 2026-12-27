package io.github.antik21.arrivals.sample

import com.solana.mobilewalletadapter.clientlib.TransactionResult
import com.solana.mobilewalletadapter.clientlib.protocol.JsonRpc20Client
import com.solana.mobilewalletadapter.common.ProtocolContract
import com.solana.publickey.SolanaPublicKey
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.wallet.KeptAuthorization
import io.github.antik21.arrivals.sample.wallet.MwaWallet
import io.github.antik21.arrivals.sample.wallet.SigningSession
import io.github.antik21.arrivals.sample.wallet.WalletLink
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals

private val FIRST = ByteArray(32) { 1 }
private val OTHER = ByteArray(32) { 2 }

private class OpenSession(
    override val accounts: List<ByteArray>,
) : SigningSession {
    override suspend fun features() = emptyList<String>()

    override suspend fun signOnly(transaction: ByteArray): ByteArray? = null

    override suspend fun signAndSend(transaction: ByteArray): ByteArray? = null
}

/** One adapter: the first session of a link authorizes, later ones reuse its token. */
private class Link : WalletLink {
    override var authorized = false
    var sessions = 0
    var refusesToken = false

    override suspend fun transact(use: suspend (SigningSession) -> Unit): TransactionResult<Unit> {
        if (refusesToken) return refused()
        authorized = true
        sessions++
        return try {
            use(OpenSession(listOf(FIRST)))
            TransactionResult.Failure("closed", IllegalStateException())
        } catch (e: ExecutionException) {
            TransactionResult.Failure("failed", e)
        }
    }

    fun refused() = TransactionResult.Failure<Unit>("refused", remote(ProtocolContract.ERROR_AUTHORIZATION_FAILED))
}

private fun remote(code: Int) = ExecutionException(JsonRpc20Client.JsonRpc20RemoteException(code, "", null))

class AuthorizationTest {
    private val links = mutableListOf<Link>()
    private var next: (Link) -> Unit = {}
    private val kept = KeptAuthorization { Link().also(next).also { links += it } }

    private suspend fun session() = kept.transact {}

    @Test
    fun theAuthorizationIsReused() =
        runBlocking<Unit> {
            session()
            session()

            assertEquals(listOf(2), links.map { it.sessions })
        }

    @Test
    fun aRefusedTokenIsDroppedAndTheWalletAuthorizesOnceMore() =
        runBlocking<Unit> {
            session()
            links.single().refusesToken = true
            session()

            assertEquals(listOf(1, 1), links.map { it.sessions })
        }

    @Test
    fun aRefusedAuthorizationIsNotAskedTwice() =
        runBlocking<Unit> {
            next = { it.refusesToken = true }
            session()

            assertEquals(1, links.size)
        }

    @Test
    fun aRefusalInsideTheSessionDropsTheTokenWithoutAskingAgain() =
        runBlocking<Unit> {
            session()
            var asked = 0
            kept.transact {
                asked++
                throw remote(ProtocolContract.ERROR_AUTHORIZATION_FAILED)
            }
            session()

            assertEquals(1, asked)
            assertEquals(listOf(2, 1), links.map { it.sessions })
        }

    @Test
    fun aTokenIsKeptOnlyForItsAccounts() =
        runBlocking<Unit> {
            session()
            kept.keepFor(FIRST)
            session()
            kept.keepFor(OTHER)
            session()

            assertEquals(listOf(2, 1), links.map { it.sessions })
        }

    private val wallet = MwaWallet { _ -> Link().also(next).also { links += it } }

    @Test
    fun connectingAlwaysAsksAnew() =
        runBlocking<Unit> {
            wallet.connect()
            wallet.connect()

            assertEquals(listOf(1, 1), links.map { it.sessions })
        }

    @Test
    fun theConnectedAccountSignsWithoutAskingAgainUntilTheAddressChanges() =
        runBlocking<Unit> {
            wallet.connect()
            wallet.sign(byteArrayOf(1), Address(SolanaPublicKey(FIRST).base58()))
            assertEquals(listOf(2), links.map { it.sessions })

            wallet.addressChosen(Address(SolanaPublicKey(OTHER).base58()))
            wallet.sign(byteArrayOf(1), Address(SolanaPublicKey(FIRST).base58()))
            assertEquals(listOf(2, 1), links.map { it.sessions })
        }

    @Test
    fun aWrongAccountIsForgotten() =
        runBlocking<Unit> {
            val other = Address(SolanaPublicKey(OTHER).base58())
            assertEquals(SignResult.NotSigned(WalletProblem.WrongAccount), wallet.sign(byteArrayOf(1), other))
            wallet.sign(byteArrayOf(1), other)

            assertEquals(listOf(1, 1), links.map { it.sessions })
        }
}
