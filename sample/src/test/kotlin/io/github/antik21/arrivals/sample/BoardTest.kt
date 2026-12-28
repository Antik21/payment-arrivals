package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.OrderStore
import io.github.antik21.arrivals.sample.logic.PaymentStore
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.present.requestUi
import io.github.antik21.arrivals.scan.HistoryState
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.ScanUpdate
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.time.Duration
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class Shop :
    OrderStore,
    PaymentStore {
    val saved = mutableListOf<PaymentOrder>()
    var stored = listOf<ObservedTransfer>()
    var lost = listOf<ObservedTransfer>()
    var full = false
    var complete = true
    var scanned = listOf<PaymentOrder>()
    var takes: Duration = Duration.ZERO
    var clock: TestClock? = null

    override suspend fun all() = saved.toList()

    override suspend fun add(order: PaymentOrder) {
        if (full) throw IOException("disk full")
        saved += order
    }

    override suspend fun transfers() = stored

    override suspend fun vanished() = lost

    override suspend fun history(address: Address): HistoryState? = null

    override suspend fun apply(update: ScanUpdate) = Unit

    fun scan(orders: List<PaymentOrder>): ScanReport {
        scanned = orders
        clock?.advance(takes)
        val failures = if (complete) emptyList() else listOf(RpcException.Unreachable("down"))
        val incomplete = if (complete) emptySet() else orders.map { it.id }.toSet()
        return ScanReport(stored, incomplete, emptyList(), complete, failures)
    }
}

internal object NoRefunds : RefundStore {
    override suspend fun all() = emptyList<RefundRecord>()

    override suspend fun add(record: RefundRecord) = Unit

    override suspend fun reserve(
        record: RefundRecord,
        limit: TokenAmount,
    ) = false

    override suspend fun markSigned(
        id: String,
        signature: String,
        signed: ByteArray?,
        verified: Boolean,
    ) = false

    override suspend fun markUndetermined(
        id: String,
        signature: String?,
    ) = Unit

    override suspend fun land(
        id: String,
        signature: String,
    ) = Unit

    override suspend fun correct(
        id: String,
        state: RefundState,
    ) = Unit

    override suspend fun markExpired(id: String) = Unit

    override suspend fun close(
        id: String,
        state: RefundState,
    ) = Unit
}

class BoardTest {
    private val shop = Shop()
    private val clock = TestClock()
    private var board = newBoard()

    private fun newBoard(): Board {
        var ids = 0
        shop.clock = clock
        return Board(
            orders = shop,
            payments = shop,
            refunds = NoRefunds,
            scan = { shop.scan(it) },
            factory = OrderFactory(clock),
            time = clock,
            uptime = clock,
            newId = { "o${++ids}" },
        )
    }

    private suspend fun create() = board.create(WALLET, Token.DEVNET_USDC, "10", null)

    private fun request(id: String = "o1"): RequestUi {
        val ledger = (board.state.value as BoardState.Ready).ledger
        return ledger
            .views(clock.now(), clock.elapsed())
            .first { it.order.id == id }
            .requestUi(clock.now(), NfcUi.Ready)
    }

    private suspend fun poll(complete: Boolean) {
        shop.complete = complete
        board.poll()
    }

    private fun pays(
        order: PaymentOrder,
        units: ULong,
        confirmation: Confirmation = Confirmation.Finalized,
        signature: String = "pay1",
    ) = transfer(signature, units, confirmation, order.reference)

    @Test
    fun anOrderThatWasNotSavedNeverShows() =
        runBlocking<Unit> {
            shop.full = true
            assertFails { create() }
            assertTrue((board.state.value as BoardState.Ready).ledger.orders.isEmpty())
        }

    @Test
    fun referencesAreNeverReused() =
        runBlocking<Unit> {
            val references = List(200) { create().reference }
            assertEquals(200, references.toSet().size)
        }

    @Test
    fun repeatedFailuresHideTheCodeAndOneDoesNot() =
        runBlocking<Unit> {
            create()
            poll(complete = true)
            assertNotNull(request().offeredCode)

            poll(complete = false)
            assertEquals(CheckUi.Retrying, request().check)
            assertNotNull(request().offeredCode)
            poll(complete = false)
            assertNotNull(request().offeredCode)

            poll(complete = false)
            assertEquals(CheckUi.Failed, request().check)
            assertNull(request().offeredCode)
            assertNotNull(request().code, "it can still be shown by a deliberate action")
            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
        }

    @Test
    fun aNewRequestThatCannotBeCheckedKeepsItsCodeUntilTheThirdFailure() =
        runBlocking<Unit> {
            create()
            assertEquals(CheckUi.First, request().check)
            repeat(2) {
                poll(complete = false)
                assertNotNull(request().offeredCode)
            }
            poll(complete = false)
            assertNull(request().offeredCode)
        }

    @Test
    fun aReopenedOrderOffersNoCodeBeforeItWasChecked() =
        runBlocking<Unit> {
            create()
            board = newBoard()
            board.load()
            assertEquals(CheckUi.Rechecking, request().check)
            assertNull(request().offeredCode)

            poll(complete = false)
            assertEquals(CheckUi.Failed, request().check)

            poll(complete = true)
            assertNotNull(request().offeredCode)
        }

    @Test
    fun anOldAnswerIsNotRepeatedAfterABreak() =
        runBlocking<Unit> {
            create()
            poll(complete = true)
            clock.advance(Duration.ofSeconds(30))
            board.resumed()
            assertNotNull(request().offeredCode)

            clock.advance(Duration.ofMinutes(2))
            board.resumed()
            assertNull(request().offeredCode)
            assertEquals(CheckUi.Rechecking, request().check)
        }

    @Test
    fun aPartPaymentAsksForTheRestUnderTheSameReference() =
        runBlocking<Unit> {
            val order = create()
            shop.stored = listOf(pays(order, 7_500_000u))
            poll(complete = true)

            val code = assertNotNull(request().offeredCode)
            val uri = TransferRequest.parse(code.uri)
            assertEquals("2.5", uri.amount)
            assertEquals(listOf(order.reference), uri.references)
            assertEquals("2.50 USDC", code.asks.text)
        }

    @Test
    fun aTransferSeenByAnIncompleteScanHidesTheCode() =
        runBlocking<Unit> {
            val order = create()
            poll(complete = true)
            shop.stored = listOf(pays(order, 4_000_000u))
            poll(complete = false)

            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
            assertNull(request().offeredCode)
        }

    @Test
    fun paidIsNeverSaidWithoutTransfersThatCoverTheOrder() =
        runBlocking<Unit> {
            val order = create()
            val random = Random(7)
            var units = 0uL
            repeat(500) { round ->
                val roll = random.nextInt(4)
                shop.stored =
                    List(random.nextInt(3)) {
                        pays(
                            order,
                            random.nextLong(1, 6_000_000).toULong(),
                            Confirmation.entries.random(random),
                            "s$it",
                        )
                    }
                if (roll == 0) clock.advance(Duration.ofSeconds(100))
                if (roll == 1) board.resumed()
                poll(complete = random.nextBoolean())
                units = shop.stored.filter { it.confirmation != Confirmation.Dropped }.sumOf { it.amount.baseUnits }
                if (units < order.amount.baseUnits) {
                    assertFalse(request().shownStatus is OrderStatusUi.Paid, "round $round: $units")
                }
            }
        }

    @Test
    fun aVanishedTransferIsToldOnItsOrder() =
        runBlocking<Unit> {
            val order = create()
            val payment = pays(order, 10_000_000u, Confirmation.Confirmed)
            shop.stored = listOf(payment)
            poll(complete = true)
            assertEquals(OrderStatusUi.Paid(finalized = false), request().status)

            shop.stored = listOf(payment.copy(confirmation = Confirmation.Dropped))
            shop.lost = shop.stored
            poll(complete = true)

            assertEquals(OrderStatusUi.AwaitingPayment, request().status)
            assertEquals(listOf("10.00 USDC"), request().vanished)
        }

    @Test
    fun aPaidOrderThatVanishedIsNotRememberedAsPaidWhenChecksFail() =
        runBlocking<Unit> {
            val order = create()
            shop.stored = listOf(pays(order, 10_000_000u, Confirmation.Confirmed))
            poll(complete = true)
            shop.stored = emptyList()
            poll(complete = false)

            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
            assertNull(request().offeredCode)
        }

    @Test
    fun everyOrderIsScannedAlsoAfterTheAddressChanged() =
        runBlocking<Unit> {
            create()
            board.create(PAYER, Token.DEVNET_USDC, "1", null)
            poll(complete = true)

            assertEquals(setOf(WALLET, PAYER), shop.scanned.map { it.recipient }.toSet())
        }

    @Test
    fun aNodeThatStopsAnsweringHidesTheCodeWithinHalfAMinute() =
        runBlocking<Unit> {
            create()
            poll(complete = true)
            clock.advance(Duration.ofSeconds(25))
            assertNotNull(request().offeredCode)

            clock.advance(Duration.ofSeconds(6))
            assertNull(request().offeredCode)
            assertEquals(CheckUi.Failed, request().check)
            assertEquals(OrderStatusUi.Unknown, request().shownStatus)
        }

    @Test
    fun aNewOrAReopenedOrderThatNeverGetsAnAnswerSaysSoToo() =
        runBlocking<Unit> {
            create()
            clock.advance(Duration.ofSeconds(31))
            assertNull(request().offeredCode)
            assertEquals(CheckUi.Failed, request().check)

            board = newBoard()
            board.load()
            assertEquals(CheckUi.Rechecking, request().check)
            clock.advance(Duration.ofSeconds(31))
            assertEquals(CheckUi.Failed, request().check)
        }

    @Test
    fun oneShortFailureDoesNotHideTheCode() =
        runBlocking<Unit> {
            create()
            poll(complete = true)
            clock.advance(Duration.ofSeconds(4))
            poll(complete = false)
            clock.advance(Duration.ofSeconds(8))
            assertNotNull(request().offeredCode)
        }

    @Test
    fun aSlowNodeThatAnswersIsNotMisjudged() =
        runBlocking<Unit> {
            create()
            shop.takes = Duration.ofSeconds(20)
            poll(complete = true)
            // The pause, then the next round, just as slow.
            clock.advance(Duration.ofSeconds(4 + 20))
            assertNotNull(request().offeredCode)
            assertEquals(CheckUi.Current, request().check)
            clock.advance(Duration.ofSeconds(30))
            assertNull(request().offeredCode)
        }

    @Test
    fun checkingAgainIsShownAtOnceAndOffersNoCodeByItself() =
        runBlocking<Unit> {
            create()
            poll(complete = true)
            clock.advance(Duration.ofSeconds(31))

            board.recheck()

            assertEquals(CheckUi.Rechecking, request().check)
            assertNull(request().offeredCode)
            poll(complete = false)
            assertEquals(CheckUi.Failed, request().check)
        }
}
