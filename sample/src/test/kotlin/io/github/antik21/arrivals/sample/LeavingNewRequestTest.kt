package io.github.antik21.arrivals.sample

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** What was asked or said during one visit to the form does not reach into the next. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LeavingNewRequestTest {
    private val database = openDatabase("leaving.db")
    private val orders = RoomOrderStore(database)
    private val clock = TestClock()
    private val nodes = FakeNodes()
    private val dispatcher = UnconfinedTestDispatcher()
    private val gate = CompletableDeferred<Unit>()
    private var ids = 0
    private val board =
        Board(
            orders = orders,
            payments = RoomPaymentStore(database),
            refunds = RoomRefundStore(database),
            scan = { ScanReport(emptyList(), emptySet(), emptyList(), true, emptyList()) },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o${++ids}" },
        )
    private val settings =
        object : Settings {
            override var receivingAddress: Address? = WALLET
        }

    @BeforeTest
    fun main() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun reset() {
        Dispatchers.resetMain()
        database.close()
    }

    private fun model() =
        NewRequestViewModel(SavedStateHandle(), board, settings, Token.DEVNET_USDC, nodes, clock).apply { amount("5") }

    // Room answers on its own threads.
    private suspend fun NewRequestViewModel.settled() {
        withTimeout(10_000) { state.first { !it.creating } }
        delay(300)
    }

    private fun slowClock(off: Duration) {
        nodes.clock = {
            gate.await()
            clock.now().plus(off)
        }
    }

    @Test
    fun theRefusedAddressIsForgottenWithTheVisit() =
        runBlocking<Unit> {
            nodes.answer = { if (it == WALLET) AddressKind.TokenAccount else AddressKind.Wallet }
            val model = model()
            model.create()
            model.settled()

            model.screenLeft()

            assertNull(model.state.value.blocked)
        }

    @Test
    fun aWarningThatArrivesAfterLeavingIsDropped() =
        runBlocking<Unit> {
            slowClock(Duration.ofMinutes(10))
            val model = model()
            model.create()

            model.screenLeft()
            assertEquals(false, model.state.value.creating)
            gate.complete(Unit)
            model.settled()
            dispatcher.scheduler.advanceTimeBy(1_100)

            assertNull(model.state.value.blocked)
        }

    @Test
    fun leavingDuringTheCheckCreatesNothing() =
        runBlocking<Unit> {
            slowClock(Duration.ZERO)
            val model = model()
            model.create()

            model.screenLeft()
            gate.complete(Unit)
            model.settled()

            assertEquals(emptyList(), orders.all())
            assertNull(model.created.value)
        }

    @Test
    fun anAddressChangedDuringTheCheckGetsNoOrder() =
        runBlocking<Unit> {
            slowClock(Duration.ZERO)
            val model = model()
            model.create()

            settings.receivingAddress = PAYER
            gate.complete(Unit)
            model.settled()

            assertEquals(emptyList(), orders.all())
            model.create()
            withTimeout(10_000) { model.created.first { it != null } }
            assertEquals(listOf(PAYER), orders.all().map { it.recipient })
        }

    @Test
    fun aKeyThatBeatsTheLockOfTheFieldsChangesNothing() =
        runBlocking<Unit> {
            val model = model()
            model.note("table 7")
            nodes.clock = {
                gate.await()
                TestClock().now()
            }
            model.create()
            val pressed = model.state.value

            model.amount("50")
            model.note("table 70")

            val now = model.state.value
            assertEquals(pressed.copy(revision = now.revision), now)
            // The fields are told to read the model again.
            assertNotEquals(pressed.revision, now.revision)
            gate.complete(Unit)
            model.settled()
            assertEquals("5 table 7", orders.all().single().let { "${it.amount.toDecimalString()} ${it.message}" })
        }
}
