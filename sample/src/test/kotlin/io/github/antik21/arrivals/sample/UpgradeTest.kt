package io.github.antik21.arrivals.sample

import android.database.sqlite.SQLiteDatabase
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.RoomNoticeStore
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.RoomScanStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.Check
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.present.detailsUi
import io.github.antik21.arrivals.sample.present.takesPayment
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val NAME = "upgrade.db"
private const val SCHEMA = "schemas/io.github.antik21.arrivals.sample.data.ArrivalsDatabase/1.json"

/** From the database the previous version of the app wrote, built from its exported schema. */
@RunWith(RobolectricTestRunner::class)
class UpgradeTest {
    private val clock = TestClock(START + Duration.ofDays(1))

    private fun SQLiteDatabase.createVersionOne() {
        val schema = JSONObject(File(SCHEMA).readText()).getJSONObject("database")
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) execSQL(setup.getString(i))
        version = 1
    }

    // A paid order with one refund back and one nobody can tell about, and a row in every other table.
    private fun oldDatabase(also: List<String> = emptyList()) {
        val path = RuntimeEnvironment.getApplication().getDatabasePath(NAME)
        path.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(path, null)
        db.createVersionOne()
        val mint = order().token.mint
        db.execSQL(
            "INSERT INTO orders VALUES ('o1', '$WALLET', '$mint', 6, 'USDC', '10000000', " +
                "'$REFERENCE', '$START', '${START + Duration.ofMinutes(15)}', 'Shop', 'Table 4', NULL)",
        )
        val columns = "'10000000', 6, '$WALLET,$REFERENCE', '$PAYER', 100, 0, '$START'"
        val gone = sig("gone").base58
        db.execSQL("INSERT INTO transfers VALUES ('$PAY1', '$WALLET', '$mint', 1, $columns, 'Finalized', '$REFERENCE')")
        db.execSQL("INSERT INTO vanished VALUES ('$gone', '$WALLET', '', 0, $columns, 'Dropped', '$REFERENCE')")
        db.execSQL("INSERT INTO histories VALUES ('$REFERENCE', 'c', 1, 2, 'b', 3, 'n', 4, 5, 6)")
        val refund = "'o1', '$PAY1', '$WALLET', '$PAYER'"
        db.execSQL(
            "INSERT INTO refunds VALUES ('r1', $refund, '3000000', 6, 500, '$START', 'Landed', '${sig("sent").base58}', x'010203', 1, 0)",
        )
        db.execSQL(
            "INSERT INTO refunds VALUES ('r2', $refund, '2000000', 6, 500, '$START', 'Undetermined', NULL, NULL, 0, 1)",
        )
        also.forEach(db::execSQL)
        db.close()
    }

    private fun refundRow(
        id: String,
        transfer: String,
        state: String,
        signature: String = "NULL",
    ) = "INSERT INTO refunds VALUES ('$id', 'o1', '$transfer', '$WALLET', '$PAYER', '1000000', 6, 500, '$START', " +
        "'$state', $signature, NULL, 0, 0)"

    private fun oldPath() = RuntimeEnvironment.getApplication().getDatabasePath(NAME).path

    private fun upgraded(also: List<String> = emptyList()): ArrivalsDatabase {
        oldDatabase(also)
        return openDatabase(NAME)
    }

    private fun silentScanner(database: ArrivalsDatabase): Scanner {
        val rpc =
            RpcClient(Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash), { throw IOException() })
        return Scanner(rpc, RoomScanStore(database))
    }

    private fun board(
        database: ArrivalsDatabase,
        scanner: Scanner = silentScanner(database),
    ) = Board(
        orders = RoomOrderStore(database),
        notices = RoomNoticeStore(database),
        refunds = RoomRefundStore(database),
        scan = scanner::scan,
        known = scanner::stored,
        factory = OrderFactory(clock),
        time = clock,
        uptime = clock,
        newId = { "o2" },
    )

    private fun Board.view() =
        (state.value as BoardState.Ready)
            .ledger
            .views(clock.instant(), clock.elapsed())
            .single()

    private fun Board.details(): OrderDetailsUi = view().detailsUi((state.value as BoardState.Ready).ledger.refunds)

    @Test
    fun ordersRefundsAndNoticesSurviveAndTheRestStartsEmpty() =
        runBlocking<Unit> {
            val database = upgraded()

            assertEquals(
                listOf(order().copy(message = "Table 4")).map { it.id },
                RoomOrderStore(database).all().map { it.id },
            )
            assertEquals("Table 4", RoomOrderStore(database).all().single().message)
            val refunds = RoomRefundStore(database).all().sortedBy { it.id }
            assertEquals(listOf(RefundState.Landed, RefundState.Undetermined), refunds.map { it.state })
            assertContentEquals(byteArrayOf(1, 2, 3), refunds.first().signed)
            assertEquals(listOf(sig("gone")), RoomNoticeStore(database).vanished().map { it.signature })
            assertTrue(RoomScanStore(database).read().isEmpty())
            database.close()
        }

    @Test
    fun aPaidOrderIsUncheckedAndNeverUnpaidUntilItsHistoriesAreReadAgain() =
        runBlocking<Unit> {
            val database = upgraded()
            val board = board(database)

            board.load()
            assertEquals(Check.Rechecking, board.view().check)
            assertEquals(OrderStatusUi.Unknown, board.details().status)
            repeat(3) { board.poll() }
            assertEquals(Check.Failed, board.view().check)
            assertEquals(OrderStatusUi.Unknown, board.details().status)
            assertFalse(board.view().takesPayment(clock.instant()))
            database.close()
        }

    @Test
    fun refundsOfAPaymentNotReadAgainStayOnTheOrderAndOfferNoNewOne() =
        runBlocking<Unit> {
            val database = upgraded()
            val board = board(database)
            board.load()

            val page = board.details()
            assertTrue(page.transfers.isEmpty())
            val unread = page.unread.single()
            assertEquals(PAY1, unread.signature)
            assertEquals("r2", (unread.open as TransferRefundUi.Undetermined).refundId)
            assertEquals("3.00 USDC", unread.refunded?.amount)
            database.close()
        }

    @Test
    fun onceReadAgainThePaymentTakesItsRefundsBack() =
        runBlocking<Unit> {
            val database = upgraded()
            val scanner = silentScanner(database)
            val paid = transfer(PAY1, confirmation = Confirmation.Finalized)
            val board =
                Board(
                    RoomOrderStore(database),
                    RoomNoticeStore(database),
                    RoomRefundStore(database),
                    { readWhole(it, listOf(paid)) },
                    scanner::stored,
                    OrderFactory(clock),
                    clock,
                    clock,
                    { "o2" },
                )
            board.poll()

            val page = board.details()
            assertTrue(page.unread.isEmpty())
            assertEquals(
                "3.00 USDC",
                page.transfers
                    .single()
                    .refunded
                    ?.amount,
            )
            assertEquals("r2", (page.transfers.single().refundState as TransferRefundUi.Undetermined).refundId)
            assertNull(page.transfers.single().failedRefund)
            database.close()
        }

    @Test
    fun refundsCaughtInTheWalletOrSignedStayOpen() =
        runBlocking<Unit> {
            val signed = sig("waiting").base58
            val database =
                upgraded(
                    listOf(
                        refundRow("r3", PAY2, "Signing"),
                        refundRow("r4", sig("pay3").base58, "Signed", "'$signed'"),
                    ),
                )

            val refunds = RoomRefundStore(database).all().associateBy { it.id }

            assertEquals(RefundState.Signing, refunds.getValue("r3").state)
            assertEquals(RefundState.Signed, refunds.getValue("r4").state)
            assertEquals(signed, refunds.getValue("r4").signature)
            database.close()
        }

    @Test
    fun aDamagedRowDoesNotStopTheUpgradedApp() =
        runBlocking<Unit> {
            val database =
                upgraded(
                    listOf(
                        refundRow("r3", "junk", "Signed", "'junk'"),
                        "UPDATE vanished SET signature = 'junk'",
                    ),
                )
            val board = board(database)

            board.load()

            assertTrue(board.details().unread.any { it.damaged })
            assertTrue(board.view().vanished.isEmpty())
            database.close()
        }

    @Test
    fun anUpgradeThatFailsHalfWayChangesNothingAndMayBeRepeated() =
        runBlocking<Unit> {
            // The last statement of the migration then throws.
            oldDatabase(listOf("DROP TABLE histories"))
            val broken = openDatabase(NAME)
            assertFails { RoomOrderStore(broken).all() }
            broken.close()

            SQLiteDatabase.openDatabase(oldPath(), null, SQLiteDatabase.OPEN_READWRITE).use {
                assertEquals(1, it.version)
                it.rawQuery("SELECT count(*) FROM transfers", null).use { rows ->
                    assertTrue(rows.moveToFirst() && rows.getInt(0) > 0)
                }
                it.execSQL("CREATE TABLE histories (address TEXT)")
            }
            val database = openDatabase(NAME)
            assertEquals(1, RoomOrderStore(database).all().size)
            assertEquals(2, RoomRefundStore(database).all().size)
            database.close()
        }
}
