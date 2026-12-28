package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.DismissAnswer
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundChain
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.RefundRecovery
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.history
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal const val LAST_VALID = 500L

/** One empty signature and a short message, as the builder returns it. */
internal val BUILT = byteArrayOf(1) + ByteArray(64) + byteArrayOf(9, 8, 7)
internal val SIGNED = byteArrayOf(1) + ByteArray(64) { 5 } + byteArrayOf(9, 8, 7)

internal class FakeChain : RefundChain {
    var down = false
    var sendFails = false
    var builds = 0
    val refunded = mutableListOf<ULong>()
    val sent = mutableListOf<ByteArray>()
    var onSend: suspend () -> Unit = {}

    override suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destination: Address?,
    ): RefundTransaction {
        if (down) throw RpcException.Unreachable("down")
        builds++
        refunded += alreadyRefunded.baseUnits
        return RefundTransaction(BUILT, destination ?: PAYER, amount, false, LAST_VALID)
    }

    override suspend fun send(signed: ByteArray) {
        onSend()
        sent += signed
        if (sendFails) throw RpcException.Unreachable("lost")
    }
}

internal class FakeWallet : Wallet {
    var answer: suspend () -> SignResult = { SignResult.Signed(SIGNED) }
    var asked = 0

    override suspend fun connect() = ConnectResult.Problem(WalletProblem.NoWallet)

    override suspend fun sign(
        transaction: ByteArray,
        account: Address,
    ): SignResult {
        asked++
        return answer()
    }
}

internal abstract class RefundFlowFixture {
    protected val chain = FakeChain()
    protected val wallet = FakeWallet()
    protected var outcome: TransactionOutcome? = TransactionOutcome.StillPossible
    protected val asked = mutableListOf<Pair<String, Long>>()
    protected var onOutcome: (String) -> Unit = {}
    protected var onFind: suspend () -> Unit = {}
    protected var wrapStore: (RefundStore) -> RefundStore = { it }
    protected val clock = TestClock()
    protected var observed = listOf(transfer())
    protected var others = emptyList<PaymentOrder>()
    protected var search: RefundSearch? = RefundSearch.NothingSeen(null)
    protected val searched = mutableListOf<SentRefundQuery>()
    protected val resumed = mutableListOf<String?>()
    protected var database: ArrivalsDatabase = openDatabase()
    protected var store = RoomRefundStore(database)
    protected var flow = newFlow()
    protected var ids = 0

    @After
    fun close() = database.close()

    protected fun newFlow() =
        RefundFlow(
            store = wrapStore(store),
            chain = chain,
            recovery =
                object : RefundRecovery {
                    override suspend fun outcome(
                        signature: String,
                        lastValidBlockHeight: Long,
                    ): TransactionOutcome {
                        asked += signature to lastValidBlockHeight
                        onOutcome(signature)
                        return outcome ?: throw RpcException.Unreachable("down")
                    }

                    override suspend fun find(
                        query: SentRefundQuery,
                        resumeBefore: String?,
                    ): RefundSearch {
                        onFind()
                        searched += query
                        resumed += resumeBefore
                        return search ?: throw RpcException.Unreachable("down")
                    }
                },
            wallet = wallet,
            time = clock,
            newId = { "r${++ids}" },
            orders = { listOf(order()) + others },
            transfers = { observed },
        )

    protected fun killProcess() {
        database.close()
        database = openDatabase()
        store = RoomRefundStore(database)
        flow = newFlow()
    }

    protected suspend fun refund(
        units: ULong = 10_000_000u,
        shown: String? = null,
    ) = flow.send(order(), transfer(), usdc(units), null, shown ?: seen())

    /** The order's refunds as a form opened now would show them. */
    protected suspend fun seen() = store.all().history("o1")

    protected suspend fun only() = store.all().single()

    protected suspend fun assertNoSecondRefund() {
        val before = wallet.asked
        val built = chain.builds
        assertEquals(RefundAttempt.AlreadyOpen, refund(1u))
        assertEquals(built, chain.builds, "a second refund was built")
        assertEquals(before, wallet.asked, "the wallet was opened for a second refund")
    }

    /** The wallet returned other bytes: nothing was sent by the app, and the chain may or may not take them. */
    protected suspend fun changedByTheWallet() {
        wallet.answer = { SignResult.Signed(SIGNED.copyOf().also { it[it.lastIndex] = 8 }) }
        refund()
    }
}
