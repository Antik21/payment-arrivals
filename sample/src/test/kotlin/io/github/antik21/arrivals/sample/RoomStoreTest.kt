package io.github.antik21.arrivals.sample

import androidx.room3.useWriterConnection
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.sample.data.RoomNoticeStore
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.RoomScanStore
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.testing.checkScanStore
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class RoomStoreTest {
    @Test
    fun passesTheLibraryContract() =
        runBlocking<Unit> {
            val database = openDatabase()
            checkScanStore(RoomScanStore(database))
            database.close()
        }

    // A cursor window holds 2 MB: these rows need a dozen of them.
    @Test
    fun valuesBeyondOneCursorWindowAreReadWholeAfterReopening() =
        runBlocking<Unit> {
            val large = (1..300).associate { "history:$it" to "$it".padEnd(64 * 1024, 'x') }
            val many = (1..3_000).associate { "transfer:$it" to "$it" }
            var database = openDatabase()
            RoomScanStore(database).write(large + many)
            database.close()

            database = openDatabase()
            assertEquals(large + many, RoomScanStore(database).read())
            RoomScanStore(database).write(many.mapValues { null })
            assertEquals(large, RoomScanStore(database).read())
            database.close()
        }

    @Test
    fun aFailedWriteLeavesNothingBehind() =
        runBlocking<Unit> {
            val database = openDatabase()
            val store = RoomScanStore(database)
            store.write(mapOf("old" to "1"))
            database.useWriterConnection { connection ->
                connection.usePrepared(
                    "CREATE TRIGGER fail BEFORE INSERT ON entries WHEN NEW.value = 'no' " +
                        "BEGIN SELECT RAISE(ABORT, 'disk'); END",
                ) { it.step() }
            }

            assertFails { store.write(mapOf("old" to null, "new" to "2", "broken" to "no")) }

            assertEquals(mapOf("old" to "1"), store.read())
            database.close()
        }

    @Test
    fun ordersSurviveReopeningWithoutLoss() =
        runBlocking<Unit> {
            val order = order(amount = ULong.MAX_VALUE).copy(message = "Table 4", memo = null)
            var database = openDatabase()
            RoomOrderStore(database).add(order)
            database.close()

            database = openDatabase()
            assertEquals(listOf(order), RoomOrderStore(database).all())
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
    fun aNoticeSurvivesARestartAndIsDroppedWhenTheTransferReturns() =
        runBlocking<Unit> {
            var database = openDatabase()
            val gone = transfer(amount = ULong.MAX_VALUE, confirmation = Confirmation.Dropped, payer = null)
            val sol = transfer("sol", confirmation = Confirmation.Dropped).copy(asset = Asset.Sol)
            RoomNoticeStore(database).record(emptyList(), listOf(gone, sol))
            database.close()

            database = openDatabase()
            val store = RoomNoticeStore(database)
            assertEquals(setOf(gone, sol), store.vanished().toSet())
            // The library repeats a notice until it is acknowledged.
            store.record(emptyList(), listOf(gone))
            assertEquals(2, store.vanished().size)

            store.record(listOf(gone), emptyList())
            assertEquals(listOf(sol), store.vanished())
            database.close()
        }

    @Test
    fun refundsOfATransferAreReservedOneAtATimeAndNeverAboveIt() =
        runBlocking<Unit> {
            val database = openDatabase()
            val store = RoomRefundStore(database)
            val key = TransferKey(PAY1, WALLET)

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
