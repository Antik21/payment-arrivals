package io.github.antik21.arrivals.sample

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
import io.github.antik21.arrivals.sample.screen.SetupViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ViewModelTest {
    private val database = openDatabase()
    private val orders = RoomOrderStore(database)
    private val board =
        Board(
            orders = orders,
            payments = RoomPaymentStore(database),
            refunds = RoomRefundStore(database),
            scan = { ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList()) },
            factory = OrderFactory(TestClock()),
            time = TestClock(),
            uptime = TestClock(),
            newId = { "o1" },
        )
    private val settings =
        object : Settings {
            override var receivingAddress: Address? = WALLET
        }

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun reset() {
        Dispatchers.resetMain()
        database.close()
    }

    private fun model(saved: SavedStateHandle = SavedStateHandle()) =
        NewRequestViewModel(saved, board, settings, Token.DEVNET_USDC, FakeNodes(), TestClock())

    @Test
    fun theOrderIsStoredBeforeItsScreenIsOpened() =
        runBlocking<Unit> {
            val model = model()
            model.amount("12,5")
            assertEquals(
                "12.50 USDC",
                model.state.value.asks
                    ?.text,
            )

            model.create()
            val id = model.created.filterNotNull().first()

            assertEquals(listOf(id), orders.all().map { it.id })
            assertEquals(usdc(12_500_000u), orders.all().single().amount)
        }

    @Test
    fun anAmbiguousAmountCreatesNothing() =
        runBlocking<Unit> {
            val model = model()
            model.amount("1,000")
            model.create()

            assertEquals(AmountError.Ambiguous, model.state.value.amountError)
            assertNull(model.state.value.asks)
            assertEquals(emptyList(), orders.all())
        }

    @Test
    fun theFieldTheButtonAndTheOrderShowOneNumber() =
        runBlocking<Unit> {
            val model = model()
            model.amount("\u0661\u0662\u066B\u0665")
            assertEquals("12.5", model.state.value.amount)
            assertEquals(
                "12.50 USDC",
                model.state.value.asks
                    ?.text,
            )

            model.create()
            model.created.filterNotNull().first()

            assertEquals(
                12_500_000uL,
                orders
                    .all()
                    .single()
                    .amount.baseUnits,
            )
        }

    @Test
    fun theTypedFormSurvivesAKilledProcess() {
        val saved = SavedStateHandle()
        model(saved).run {
            amount("4.5")
            note("Table 4")
        }

        assertEquals("4.5", model(saved).state.value.amount)
        assertEquals("Table 4", model(saved).state.value.note)
    }

    @Test
    fun aLongNoteIsCutBetweenWholeCharacters() {
        val model = model()
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"

        model.note("a".repeat(139) + "\uD83D\uDE00")
        assertEquals("a".repeat(139), model.state.value.note)
        model.note("a".repeat(136) + family)
        assertEquals("a".repeat(136), model.state.value.note)
        model.note("a".repeat(138) + "\uD83D\uDE00")
        assertEquals("a".repeat(138) + "\uD83D\uDE00", model.state.value.note)
    }

    @Test
    fun anAddressIsStoredOnlyWhenAccepted() {
        settings.receivingAddress = null
        val saved = SavedStateHandle()
        val model = SetupViewModel(saved, settings, noWallet, FakeNodes())
        model.type(WALLET.base58)

        model.useTyped()
        assertEquals(WALLET.base58, model.state.value.pendingAddress)
        assertNull(settings.receivingAddress)
        assertEquals(false, model.done.value)
        model.cancel()
        model.accept()
        assertNull(settings.receivingAddress)
        assertNull(SetupViewModel(saved, settings, noWallet, FakeNodes()).state.value.pendingAddress)

        model.useTyped()
        val restored = SetupViewModel(saved, settings, noWallet, FakeNodes())
        assertEquals(WALLET.base58, restored.state.value.pendingAddress)
        restored.accept()
        assertEquals(WALLET, settings.receivingAddress)
        assertEquals(true, restored.done.value)
    }

    @Test
    fun aConnectedWalletAlsoWaitsForTheYes() {
        settings.receivingAddress = REFERENCE
        val wallet =
            object : Wallet by noWallet {
                var chosen: Address? = null

                override suspend fun connect() = ConnectResult.Connected(WALLET)

                override fun addressChosen(address: Address) {
                    chosen = address
                }
            }
        val model = SetupViewModel(SavedStateHandle(), settings, wallet, FakeNodes())

        model.connect()

        assertEquals(WALLET.base58, model.state.value.pendingAddress)
        assertEquals(REFERENCE, settings.receivingAddress)
        assertNull(wallet.chosen)
        model.accept()
        assertEquals(WALLET, wallet.chosen)
    }

    private val noWallet =
        object : Wallet {
            override suspend fun connect(): ConnectResult = error("not asked")

            override suspend fun sign(
                transaction: ByteArray,
                account: Address,
            ): SignResult = error("not asked")
        }
}
