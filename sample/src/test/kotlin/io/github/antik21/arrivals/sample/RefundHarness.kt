package io.github.antik21.arrivals.sample

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.data.RoomNoticeStore
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.RefundChain
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.RefundRecovery
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.history
import io.github.antik21.arrivals.sample.logic.noticeKey
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.screen.DetailsPage
import io.github.antik21.arrivals.sample.screen.DetailsViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The details screen over real storage, with a node and a wallet that do what a test says. */
internal class RefundHarness : AutoCloseable {
    val database = openDatabase("details.db")
    val store = RoomRefundStore(database)
    var outcome = TransactionOutcome.StillPossible
    var sendFails = false
    var refusal: RefundException.Reason? = null
    var sent = 0
    var walletAsked = 0
    val builtAmounts = mutableListOf<ULong>()
    val builtRefunded = mutableListOf<ULong>()
    val builtDestinations = mutableListOf<Address?>()
    var answer: suspend (Int) -> SignResult = { SignResult.Signed(signed(it)) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    val board =
        Board(
            RoomOrderStore(database),
            RoomNoticeStore(database),
            store,
            { readWhole(it, onChain) },
            { ScanReport(onChain, emptySet()) },
            OrderFactory(TestClock()),
            TestClock(),
            TestClock(),
            { "o1" },
        )

    private val chain =
        object : RefundChain {
            override suspend fun build(
                order: PaymentOrder,
                transfer: ObservedTransfer,
                amount: TokenAmount,
                alreadyRefunded: TokenAmount,
                destination: Address?,
            ): RefundTransaction {
                refusal?.let { if (destination == null) throw RefundException.AddressRequired(it, "refused") }
                builtAmounts += amount.baseUnits
                builtRefunded += alreadyRefunded.baseUnits
                builtDestinations += destination
                return RefundTransaction(BUILT, destination ?: PAYER, amount, false, 500)
            }

            override suspend fun send(signed: ByteArray) {
                if (sendFails) throw RpcException.Unreachable("x")
                sent++
            }
        }

    private val wallet =
        object : Wallet {
            override suspend fun connect() = ConnectResult.Problem(WalletProblem.NoWallet)

            override suspend fun sign(
                transaction: ByteArray,
                account: Address,
            ) = answer(++walletAsked)
        }

    private var ids = 0
    var search: RefundSearch = RefundSearch.NothingSeen(null)

    /** The refund storage fails on every read. */
    var broken = false

    private val recovery =
        object : RefundRecovery {
            override suspend fun outcome(
                signature: String,
                lastValidBlockHeight: Long,
            ) = outcome

            override suspend fun find(
                query: SentRefundQuery,
                resumeBefore: String?,
            ) = search
        }
    val flow =
        RefundFlow(
            object : RefundStore by store {
                override suspend fun all() = if (broken) error("disk") else store.all()
            },
            chain,
            recovery,
            wallet,
            TestClock(),
            { "r${++ids}" },
            board::reloadRefunds,
            RoomOrderStore(database)::all,
        )

    /** What the store would hold: the next scan reports it. */
    private var onChain = emptyList<ObservedTransfer>()

    private fun observe(transfer: ObservedTransfer) {
        onChain = onChain.filterNot { it.noticeKey == transfer.noticeKey } + transfer
    }

    /** The order's refunds as a form opened now would show them. */
    suspend fun seen() = store.all().history("o1")

    suspend fun seed(
        paid: ULong = 10_000_000u,
        observed: ObservedTransfer = transfer(amount = paid),
    ) {
        RoomOrderStore(database).add(order())
        observe(observed)
        board.load()
    }

    suspend fun add(observed: ObservedTransfer) {
        observe(observed)
        board.poll()
    }

    fun model(saved: SavedStateHandle = SavedStateHandle()) =
        DetailsViewModel("o1", saved, board, flow, TestClock(), scope)

    suspend fun page(
        model: DetailsViewModel,
        until: (OrderDetailsUi) -> Boolean = { true },
    ) = withTimeout(TIMEOUT) {
        (model.state.first { it is DetailsPage.Content && until(it.order) } as DetailsPage.Content).order
    }

    suspend fun await(condition: suspend () -> Boolean) =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT) { while (!condition()) delay(10) } }

    /** For what must not happen: long enough for a wrongly started refund to reach the store. */
    suspend fun settle() = withContext(Dispatchers.Default) { delay(300) }

    override fun close() = database.close()

    companion object {
        private const val TIMEOUT = 5_000L
        val BUILT = byteArrayOf(1) + ByteArray(64) + byteArrayOf(9)

        fun signed(n: Int) = byteArrayOf(1) + ByteArray(64) { n.toByte() } + byteArrayOf(9)
    }
}

/** What the system hands back after it killed the process. */
internal fun SavedStateHandle.survivor() = SavedStateHandle(keys().associateWith { get<Any>(it) })
