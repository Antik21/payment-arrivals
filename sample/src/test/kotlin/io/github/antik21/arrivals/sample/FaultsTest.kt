package io.github.antik21.arrivals.sample

import android.database.sqlite.SQLiteFullException
import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.Faults
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.Uptime
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.WalletError
import io.github.antik21.arrivals.sample.present.requestUi
import io.github.antik21.arrivals.sample.screen.HistoryViewModel
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
import io.github.antik21.arrivals.sample.screen.RequestPage
import io.github.antik21.arrivals.sample.screen.RequestViewModel
import io.github.antik21.arrivals.sample.screen.SetupViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A full disk, or a bug in what the app stands on: a check that failed, not the end of the app. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class FaultsTest {
    private val shop = Shop()
    private val clock = TestClock()
    private val reported = mutableListOf<Throwable>()
    private var scan: () -> ScanReport = { ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList()) }
    private var uptimeFault: Throwable? = null
    private var ids = 0
    private val board =
        Board(
            orders = shop,
            payments = shop,
            refunds = NoRefunds,
            scan = { scan() },
            factory = OrderFactory(clock),
            time = clock,
            uptime = Uptime { uptimeFault?.let { throw it } ?: clock.elapsed() },
            newId = { "o${++ids}" },
        )
    private val settings =
        object : Settings {
            override var receivingAddress: Address? = WALLET
        }

    @BeforeTest
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        Faults.sink = reported::add
    }

    @AfterTest
    fun reset() {
        Faults.sink = {}
        Dispatchers.resetMain()
    }

    private suspend fun create() = board.create(WALLET, Token.DEVNET_USDC, "10", null)

    private fun request() =
        (board.state.value as BoardState.Ready)
            .ledger
            .views(clock.now(), clock.elapsed())
            .single()
            .requestUi(clock.now(), NfcUi.Ready)

    @Test
    fun aRoundThatBreaksAfterTheNodeAnsweredIsAFailedCheck() =
        runBlocking<Unit> {
            create()
            // Past the scan and the reads of the store, where the answers are put together.
            scan = {
                uptimeFault = ArithmeticException("overflow")
                ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList())
            }

            val result = board.poll()
            uptimeFault = null

            assertTrue(result.backOff)
            assertEquals(1, reported.size)
            scan = { throw SQLiteFullException("disk") }
            repeat(2) { board.poll() }
            assertNull(request().offeredCode)
            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
        }

    @Test
    fun aPageThatCannotBeBuiltSaysSoInsteadOfCrashing() =
        runBlocking<Unit> {
            create()
            val request = RequestViewModel("o1", board, clock) { error("no NFC service") }
            assertEquals(RequestPage.Missing, request.current())
            assertEquals(RequestPage.Missing, withTimeout(5_000) { request.state.first { it != RequestPage.Loading } })

            val history = HistoryViewModel(board, clock)
            uptimeFault = IllegalStateException("broken")
            assertEquals(HistoryUi.Failed, withTimeout(5_000) { history.state.first { it != HistoryUi.Loading } })
            assertTrue(reported.isNotEmpty())
        }

    @Test
    fun aWalletThatBreaksWhileConnectingIsAMessage() =
        runBlocking<Unit> {
            val wallet =
                object : Wallet {
                    override suspend fun connect(): ConnectResult = error("broken wallet library")

                    override suspend fun sign(
                        transaction: ByteArray,
                        account: Address,
                    ) = error("not asked")

                    override fun addressChosen(address: Address) = Unit
                }
            val model = SetupViewModel(SavedStateHandle(), settings, wallet, FakeNodes())

            runCatching { model.connect() }

            assertEquals(false, model.state.value.connecting)
            assertNotEquals(null, model.state.value.walletError)
            assertEquals(WalletError.Failed, model.state.value.walletError)
        }

    // Guards: an order that was not stored never shows a code.
    @Test
    fun aFullDiskCreatesNoRequest() =
        runBlocking<Unit> {
            board.load()
            shop.full = true
            val model =
                NewRequestViewModel(SavedStateHandle(), board, settings, Token.DEVNET_USDC, FakeNodes(), clock)
            model.amount("5")

            model.create()
            withTimeout(5_000) { model.state.first { it.saveFailed } }

            assertNull(model.created.value)
            assertTrue((board.state.value as BoardState.Ready).ledger.orders.isEmpty())
        }

    // Guards: what a scan saw and could not store is not shown, above all not as paid.
    @Test
    fun aPaymentThatCouldNotBeStoredIsNotShownAsReceived() =
        runBlocking<Unit> {
            val order = create()
            val payment = transfer("pay1", 10_000_000u, reference = order.reference)
            scan = { ScanReport(listOf(payment), emptySet(), emptyList(), true, emptyList()) }
            board.poll()
            assertEquals(OrderStatusUi.AwaitingPayment, request().shownStatus)

            scan = { throw SQLiteFullException("disk") }
            board.poll()
            assertEquals(OrderStatusUi.AwaitingPayment, request().shownStatus)
            assertEquals(1, reported.size)
        }
}
