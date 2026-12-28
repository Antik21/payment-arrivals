package io.github.antik21.arrivals.sample

import androidx.lifecycle.SavedStateHandle
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.model.RequestBlockUi
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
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
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val LIMIT = 10_000L

/** A clock difference is warned about, never a dead end: the chain's own clock may be the one that drifted. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ClockWarningTest {
    private val database = openDatabase("clock.db")
    private val orders = RoomOrderStore(database)
    private val clock = TestClock()
    private val nodes = FakeNodes()
    private val dispatcher = UnconfinedTestDispatcher()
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

    private fun off(minutes: Long) {
        nodes.clock = { clock.now().plus(Duration.ofMinutes(minutes)) }
    }

    private fun model() =
        NewRequestViewModel(SavedStateHandle(), board, settings, Token.DEVNET_USDC, nodes, clock).apply { amount("5") }

    // Returns once the tap has had its answer.
    private suspend fun NewRequestViewModel.tap() {
        create()
        withTimeout(LIMIT) { state.first { !it.creating } }
    }

    private fun aMomentLater() = dispatcher.scheduler.advanceTimeBy(1_100)

    private val NewRequestViewModel.warning get() = state.value.blocked as? RequestBlockUi.ClockOff

    @Test
    fun theFirstTapWarnsAndTheSecondCreates() =
        runBlocking<Unit> {
            for (minutes in listOf(6L, -6L)) {
                off(minutes)
                val model = model()
                val before = orders.all().size

                model.tap()
                assertNotNull(model.warning, "$minutes")
                assertEquals(before, orders.all().size)

                aMomentLater()
                model.tap()
                assertEquals(before + 1, orders.all().size, "$minutes")
                assertNull(model.state.value.blocked)
            }
        }

    @Test
    fun aDoubleTapDoesNotPassTheWarning() =
        runBlocking<Unit> {
            off(6)
            val model = model()
            model.tap()

            model.tap()

            assertEquals(false, model.warning?.ready)
            assertEquals(emptyList(), orders.all())
            aMomentLater()
            assertEquals(true, model.warning?.ready)
        }

    @Test
    fun theConfirmationHoldsForTheDifferenceThatWasShown() =
        runBlocking<Unit> {
            off(6)
            val model = model()
            model.tap()
            aMomentLater()
            off(40)

            model.tap()

            assertNotNull(model.warning)
            assertEquals(emptyList(), orders.all())
        }

    @Test
    fun clocksThatAgreeAgainTakeTheWarningAndItsConfirmationAway() =
        runBlocking<Unit> {
            off(6)
            val model = model()
            model.tap()
            aMomentLater()
            off(0)
            model.tap()
            assertNull(model.state.value.blocked)

            off(6)
            model.amount("5")
            model.tap()
            assertNotNull(model.warning)
            assertEquals(1, orders.all().size)
        }

    @Test
    fun aNodeThatFallsSilentDoesNotHoldTheConfirmedRequest() =
        runBlocking<Unit> {
            off(6)
            val model = model()
            model.tap()
            aMomentLater()
            nodes.clock = { throw RpcException.Unreachable("down") }

            model.tap()

            assertEquals(1, orders.all().size)
        }

    @Test
    fun leavingTheScreenForgetsTheWarning() =
        runBlocking<Unit> {
            off(6)
            val model = model()
            model.tap()
            aMomentLater()

            model.screenLeft()
            assertNull(model.state.value.blocked)
            model.tap()

            assertNotNull(model.warning)
            assertEquals(emptyList(), orders.all())
        }

    @Test
    fun editingTheAmountKeepsTheWarningOnScreen() {
        off(6)
        val model = model()
        runBlocking { model.tap() }

        model.amount("7")

        assertNotNull(model.warning)
    }
}
