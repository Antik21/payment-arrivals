package io.github.antik21.arrivals.sample

import androidx.room3.useWriterConnection
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.RoomNoticeStore
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.RoomScanStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.Check
import io.github.antik21.arrivals.sample.logic.NoticeStore
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.Scanner
import io.github.antik21.arrivals.testing.fillScanStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What the library reports until acknowledged, and a store it will not read. */
@RunWith(RobolectricTestRunner::class)
internal class NoticeTest {
    private val clock = TestClock()
    private var database: ArrivalsDatabase = openDatabase()
    private val gone = transfer(confirmation = Confirmation.Dropped)
    private val acknowledged = mutableListOf<List<ObservedTransfer>>()

    @After
    fun close() = database.close()

    // No node answers: everything shown comes from what is stored.
    private fun scanner(): Scanner {
        val rpc =
            RpcClient(Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash), { throw IOException() })
        return Scanner(rpc, RoomScanStore(database))
    }

    private fun board(
        scanner: Scanner,
        notices: NoticeStore = RoomNoticeStore(database),
    ) = Board(
        orders = RoomOrderStore(database),
        notices = notices,
        refunds = RoomRefundStore(database),
        scan = scanner::scan,
        known = scanner::stored,
        factory = OrderFactory(clock),
        time = clock,
        uptime = clock,
        newId = { "o2" },
        acknowledge = {
            assertEquals(it, RoomNoticeStore(database).vanished(), "Acknowledged before it was stored")
            acknowledged += it
            scanner.acknowledge(it)
        },
    )

    private fun Board.vanished() = (state.value as BoardState.Ready).ledger.vanished

    private suspend fun seed() {
        RoomOrderStore(database).add(order())
        fillScanStore(RoomScanStore(database), emptyList(), listOf(gone))
    }

    @Test
    fun aDisappearanceIsStoredShownAndThenAcknowledged() =
        runBlocking<Unit> {
            seed()
            val scanner = scanner()
            val board = board(scanner)

            board.load()

            assertEquals(listOf(gone), board.vanished())
            assertEquals(listOf(listOf(gone)), acknowledged)
            assertTrue(scanner.stored().disappeared.isEmpty())
            val after = board(scanner())
            after.load()
            assertEquals(listOf(gone), after.vanished(), "The app's own copy outlives the acknowledgement")
        }

    @Test
    fun aDisappearanceThatCouldNotBeStoredIsReportedAgain() =
        runBlocking<Unit> {
            seed()
            val scanner = scanner()
            val broken =
                object : NoticeStore by RoomNoticeStore(database) {
                    override suspend fun record(
                        present: List<ObservedTransfer>,
                        disappeared: List<ObservedTransfer>,
                    ): Unit = throw IOException("disk")
                }

            board(scanner, broken).load()

            assertTrue(acknowledged.isEmpty())
            assertEquals(listOf(gone), scanner.stored().disappeared)
        }

    @Test
    fun aDisappearanceReportedByAScanIsAcknowledgedOnlyOnceStored() =
        runBlocking<Unit> {
            RoomOrderStore(database).add(order())
            var full = true
            val notices =
                object : NoticeStore by RoomNoticeStore(database) {
                    override suspend fun record(
                        present: List<ObservedTransfer>,
                        disappeared: List<ObservedTransfer>,
                    ) {
                        if (full && disappeared.isNotEmpty()) throw IOException("disk")
                        RoomNoticeStore(database).record(present, disappeared)
                    }
                }
            val board = board(scanner(), notices)
            board.load()
            fillScanStore(RoomScanStore(database), emptyList(), listOf(gone))

            board.poll()
            assertTrue(acknowledged.isEmpty())

            full = false
            board.poll()
            assertEquals(listOf(listOf(gone)), acknowledged)
            assertEquals(listOf(gone), board.vanished())
        }

    private fun unwritable() =
        object : NoticeStore by RoomNoticeStore(database) {
            override suspend fun record(
                present: List<ObservedTransfer>,
                disappeared: List<ObservedTransfer>,
            ) {
                if (disappeared.isNotEmpty()) throw IOException("disk full")
            }
        }

    @Test
    fun storedOrdersStayOnScreenWhenANoticeCannotBeWritten() =
        runBlocking<Unit> {
            seed()
            val scanner = scanner()
            val board = board(scanner, unwritable())

            board.load()

            assertTrue(board.state.value is BoardState.Ready, "${board.state.value}")
            assertEquals(listOf(gone), board.vanished())
            assertTrue(
                (board.state.value as BoardState.Ready)
                    .ledger
                    .views(clock.instant(), clock.elapsed())
                    .single()
                    .unsaved,
            )
            assertTrue(acknowledged.isEmpty())
        }

    @Test
    fun anOrderIsNotCheckedWhileItsNoticeCannotBeWritten() =
        runBlocking<Unit> {
            RoomOrderStore(database).add(order())
            var disappeared = emptyList<ObservedTransfer>()
            val scanner = scanner()
            val board =
                Board(
                    orders = RoomOrderStore(database),
                    notices = unwritable(),
                    refunds = RoomRefundStore(database),
                    scan = {
                        readWhole(it).let { report ->
                            ScanReport(report.transfers, report.completeOrderIds, disappeared)
                        }
                    },
                    known = scanner::stored,
                    factory = OrderFactory(clock),
                    time = clock,
                    uptime = clock,
                    newId = { "o2" },
                )

            fun check() =
                (board.state.value as BoardState.Ready)
                    .ledger
                    .views(clock.instant(), clock.elapsed())
                    .single()
                    .check
            board.poll()
            assertEquals(Check.Current, check())

            disappeared = listOf(gone)
            board.poll()

            assertNotEquals(Check.Current, check())
            assertEquals(listOf(gone), board.vanished())
        }

    @Test
    fun bothAssetsOfOneTransactionAreTold() =
        runBlocking<Unit> {
            val sol = gone.copy(asset = Asset.Sol, amount = TokenAmount(1_000u, 9))
            for (notices in listOf(RoomNoticeStore(database), unwritable())) {
                database.corrupt("DELETE FROM vanished")
                database.corrupt("DELETE FROM entries")
                fillScanStore(RoomScanStore(database), emptyList(), listOf(sol, gone))
                val board = board(scanner(), notices)

                board.load()

                assertEquals(setOf(sol, gone), board.vanished().toSet())
                assertEquals(2, board.vanished().size)
            }
        }

    @Test
    fun aStoreOfAnotherNetworkIsSaidAndLeftAsItIs() =
        runBlocking<Unit> {
            RoomOrderStore(database).add(order())
            val other = Cluster("other", "http://127.0.0.1:1", REFERENCE.base58)
            fillScanStore(RoomScanStore(database), listOf(transfer()), listOf(gone), other)
            val written = RoomScanStore(database).read()
            val board = board(scanner())

            board.load()
            board.poll()
            board.load()

            assertEquals(BoardState.OtherCluster, board.state.value)
            assertEquals(written, RoomScanStore(database).read())
            assertTrue(acknowledged.isEmpty())
        }

    @Test
    fun rowsThatAreNoSignatureDoNotStopTheApp() =
        runBlocking<Unit> {
            seed()
            val scanner = scanner()
            board(scanner).load()
            database.corrupt("UPDATE vanished SET signature = 'junk'")

            val board = board(scanner())
            board.load()

            assertTrue(board.vanished().isEmpty())
        }
}

internal suspend fun ArrivalsDatabase.corrupt(sql: String) {
    useWriterConnection { connection -> connection.usePrepared(sql) { it.step() } }
}
