package io.github.antik21.arrivals.sample

import androidx.room3.useWriterConnection
import androidx.sqlite.execSQL
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.scan.HistoryState
import io.github.antik21.arrivals.scan.Resume
import io.github.antik21.arrivals.scan.ScanUpdate
import io.github.antik21.arrivals.scan.checkScanStore
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class RoomStoreTest {
    private val history = HistoryState("cursor", Resume("b", Long.MAX_VALUE, "c", 5, 4, 3), 7, 2)

    @Test
    fun passesTheLibraryContract() =
        runBlocking<Unit> {
            val database = openDatabase()
            checkScanStore(RoomPaymentStore(database))
            database.close()
        }

    @Test
    fun aFailedUpdateLeavesNothingBehind() =
        runBlocking<Unit> {
            val database = openDatabase()
            val store = RoomPaymentStore(database)
            val old = transfer(signature = "old", confirmation = Confirmation.Confirmed)
            store.apply(ScanUpdate(listOf(old), emptyList(), emptyMap()))
            // Histories are written last, so everything before them is already done when this fails.
            database.useWriterConnection {
                it.usePrepared("SELECT 1") { statement -> statement.step() }
            }
            database.useWriterConnection { connection ->
                connection.usePrepared(
                    "CREATE TRIGGER fail BEFORE INSERT ON histories BEGIN SELECT RAISE(ABORT, 'disk'); END",
                ) { it.step() }
            }

            assertFails {
                store.apply(ScanUpdate(listOf(transfer("new")), listOf(old), mapOf(WALLET to history)))
            }

            assertEquals(listOf(old), store.transfers())
            assertTrue(store.vanished().isEmpty())
            assertNull(store.history(WALLET))
            database.close()
        }

    @Test
    fun everythingSurvivesReopeningWithoutLoss() =
        runBlocking<Unit> {
            val huge = transfer(amount = ULong.MAX_VALUE, payer = null)
            val sol = transfer(signature = "sol", confirmation = Confirmation.Dropped).copy(asset = Asset.Sol)
            val order = order(amount = ULong.MAX_VALUE).copy(message = "Table 4", memo = null)
            var database = openDatabase()
            RoomOrderStore(database).add(order)
            RoomPaymentStore(database).apply(ScanUpdate(listOf(huge, sol), emptyList(), mapOf(WALLET to history)))
            database.close()

            database = openDatabase()
            val store = RoomPaymentStore(database)
            assertEquals(listOf(order), RoomOrderStore(database).all())
            assertEquals(setOf(huge, sol), store.transfers().toSet())
            assertEquals(history, store.history(WALLET))
            assertEquals(listOf(sol), store.vanished())
            database.close()
        }

    @Test
    fun aReferenceIsNeverStoredTwice() =
        runBlocking<Unit> {
            val database = openDatabase()
            val orders = RoomOrderStore(database)
            orders.add(order("a"))

            assertFails { orders.add(order("b")) }
            assertFails { orders.add(order("a", reference = OTHER_REFERENCE)) }
            assertEquals(1, orders.all().size)
            database.close()
        }

    @Test
    fun aVanishedTransferIsRememberedUntilItReturns() =
        runBlocking<Unit> {
            val database = openDatabase()
            val store = RoomPaymentStore(database)
            val confirmed = transfer(confirmation = Confirmation.Confirmed)
            val dropped = confirmed.copy(confirmation = Confirmation.Dropped)
            store.apply(ScanUpdate(listOf(confirmed), emptyList(), emptyMap()))
            store.apply(ScanUpdate(listOf(dropped), emptyList(), emptyMap()))
            assertEquals(listOf(dropped), store.vanished())

            store.apply(ScanUpdate(listOf(confirmed), emptyList(), emptyMap()))
            assertTrue(store.vanished().isEmpty())

            // Finalized as failed: deleted by the library, and still to be told.
            store.apply(ScanUpdate(emptyList(), listOf(confirmed), emptyMap()))
            assertTrue(store.transfers().isEmpty())
            assertEquals(1, store.vanished().size)
            database.close()
        }

    @Test
    fun refundsOfATransferAreReservedOneAtATimeAndNeverAboveIt() =
        runBlocking<Unit> {
            val database = openDatabase()
            val store = RoomRefundStore(database)
            val key = TransferKey("pay1", WALLET)

            fun record(
                id: String,
                units: ULong,
            ) = RefundRecord(id, "o1", key, PAYER, usdc(units), 100, START)

            assertTrue(store.reserve(record("1", 4u), usdc(10u)))
            assertFalse(store.reserve(record("2", 1u), usdc(10u)))
            store.markUndetermined("1")
            assertFalse(store.reserve(record("2", 1u), usdc(10u)))
            store.close("1", RefundState.Landed)
            assertFalse(store.reserve(record("2", 7u), usdc(10u)))
            assertTrue(store.reserve(record("2", 6u), usdc(10u)))
            // A closed refund never changes again.
            store.close("1", RefundState.Void)
            store.markUndetermined("1", "x")
            assertEquals(RefundState.Landed, store.all().first { it.id == "1" }.state)
            database.close()
        }
}
