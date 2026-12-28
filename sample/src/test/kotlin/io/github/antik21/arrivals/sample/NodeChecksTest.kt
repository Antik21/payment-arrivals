package io.github.antik21.arrivals.sample

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.RequestBlockUi
import io.github.antik21.arrivals.sample.model.WalletError
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
import io.github.antik21.arrivals.sample.screen.SetupViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val LIMIT = 10_000L
private val PROGRAM = Address("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NodeChecksTest {
    private val database = openDatabase("checks.db")
    private val orders = RoomOrderStore(database)
    private val clock = TestClock()
    private val nodes = FakeNodes()
    private val settings =
        object : Settings {
            override var receivingAddress: Address? = null
        }
    private var given = WALLET
    private val dispatcher = UnconfinedTestDispatcher()
    private val wallet =
        object : Wallet {
            override suspend fun connect() = ConnectResult.Connected(given)

            override suspend fun sign(
                transaction: ByteArray,
                account: Address,
            ): SignResult = error("not asked")
        }

    @BeforeTest
    fun main() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun reset() {
        Dispatchers.resetMain()
        database.close()
    }

    private fun setup() = SetupViewModel(SavedStateHandle(), settings, wallet, nodes)

    private fun typed() =
        setup().apply {
            type(WALLET.base58)
            useTyped()
        }

    @Test
    fun onlyAWalletIsProposedAndTheRestIsNamed() {
        val named =
            mapOf(
                AddressKind.TokenAccount to AddressError.TokenAccount,
                AddressKind.Mint to AddressError.Mint,
                AddressKind.Program to AddressError.Program,
                AddressKind.Other to AddressError.NotWallet,
            )
        for ((kind, error) in named) {
            nodes.answer = { kind }
            val state = typed().state.value
            assertEquals(error, state.addressError, kind.name)
            assertNull(state.pendingAddress, kind.name)
        }
        nodes.answer = { AddressKind.Wallet }
        assertEquals(WALLET.base58, typed().state.value.pendingAddress)
    }

    @Test
    fun anAddressTheNodeCannotJudgeIsNotAcceptedAndCanBeTriedAgain() {
        nodes.answer = { throw RpcException.Unreachable("down") }
        val model = typed()
        assertEquals(AddressError.Unchecked, model.state.value.addressError)
        assertNull(model.state.value.pendingAddress)

        nodes.answer = { AddressKind.Wallet }
        model.useTyped()
        assertEquals(WALLET.base58, model.state.value.pendingAddress)
    }

    @Test
    fun aCheckInProgressTakesNoSecondTapAndEndsWithAnEdit() {
        var cancelled = false
        nodes.answer = {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val model = typed()
        assertTrue(model.state.value.checking)
        model.useTyped()
        assertEquals(1, nodes.asked)

        model.type("x")

        assertTrue(cancelled)
        assertFalse(model.state.value.checking)
        assertNull(model.state.value.pendingAddress)
    }

    @Test
    fun anAddressFromTheWalletAppNeedsNoNodeButMustNotBeAProgram() {
        nodes.answer = { error("no node is needed") }
        given = PROGRAM
        val refused = setup()
        refused.connect()
        assertEquals(WalletError.NotAWallet, refused.state.value.walletError)
        assertNull(refused.state.value.pendingAddress)

        given = WALLET
        val taken = setup()
        taken.connect()
        assertEquals(WALLET.base58, taken.state.value.pendingAddress)
        assertEquals(0, nodes.asked)
    }

    @Test
    fun aKnownProgramTypedInIsNamedWithoutAskingTheNode() {
        nodes.answer = { throw RpcException.Unreachable("down") }
        val model = setup()
        model.type(PROGRAM.base58)

        model.useTyped()

        assertEquals(AddressError.Program, model.state.value.addressError)
        assertEquals(0, nodes.asked)
    }

    private val board =
        Board(
            orders = orders,
            payments = RoomPaymentStore(database),
            refunds = RoomRefundStore(database),
            scan = { ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList()) },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o1" },
        )

    // Returns once the tap has had its answer, either way.
    private suspend fun create(recipient: Address = WALLET): NewRequestViewModel {
        settings.receivingAddress = recipient
        val model = NewRequestViewModel(SavedStateHandle(), board, settings, Token.DEVNET_USDC, nodes, clock)
        model.amount("5")
        model.create()
        withTimeout(LIMIT) { model.state.first { !it.creating } }
        return model
    }

    @Test
    fun aSmallDifferenceOrASilentNodeDoesNotStopARequest() =
        runBlocking<Unit> {
            nodes.clock = { clock.now().plus(Duration.ofMinutes(4)) }
            assertNull(create().state.value.blocked)
            assertEquals(1, orders.all().size)
        }

    @Test
    fun aNodeThatNeverAnswersDelaysARequestByTwoSeconds() =
        runBlocking<Unit> {
            nodes.clock = { awaitCancellation() }
            nodes.answer = { awaitCancellation() }
            settings.receivingAddress = WALLET
            val model = NewRequestViewModel(SavedStateHandle(), board, settings, Token.DEVNET_USDC, nodes, clock)
            model.amount("5")

            model.create()
            dispatcher.scheduler.advanceTimeBy(1_900)
            assertTrue(model.state.value.creating)
            dispatcher.scheduler.advanceTimeBy(200)

            withTimeout(LIMIT) { model.state.first { !it.creating } }
            assertEquals(1, orders.all().size)
        }

    @Test
    fun aSavedAddressThatIsNotAWalletTakesNoNewRequest() =
        runBlocking<Unit> {
            nodes.answer = { AddressKind.TokenAccount }
            val model = create()

            assertEquals(RequestBlockUi.BadAddress(AddressError.TokenAccount), model.state.value.blocked)
            assertEquals(emptyList(), orders.all())
        }

    @Test
    fun aSavedProgramAddressIsRefusedEvenWithASilentNode() =
        runBlocking<Unit> {
            nodes.answer = { throw RpcException.Unreachable("down") }

            assertEquals(RequestBlockUi.BadAddress(AddressError.Program), create(PROGRAM).state.value.blocked)
            assertEquals(emptyList(), orders.all())
        }

    @Test
    fun connectingAWalletEndsTheCheckOfATypedAddress() {
        var cancelled = false
        nodes.answer = {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        val model = typed()

        model.connect()

        assertTrue(cancelled)
        assertFalse(model.state.value.checking)
        assertEquals(WALLET.base58, model.state.value.pendingAddress)
    }
}
