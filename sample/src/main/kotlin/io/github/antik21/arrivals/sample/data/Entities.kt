package io.github.antik21.arrivals.sample.data

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase

// ULong amounts are TEXT: a SQLite integer is signed and would read the upper half as negative.
@Entity(tableName = "orders", indices = [Index("reference", unique = true)])
data class OrderRow(
    @PrimaryKey val id: String,
    val recipient: String,
    val mint: String,
    val decimals: Int,
    val symbol: String,
    val baseUnits: String,
    val reference: String,
    val createdAt: String,
    val expiresAt: String,
    val label: String?,
    val message: String?,
    val memo: String?,
)

/** Empty [mint] means SOL: a primary key column cannot be null. */
data class TransferColumns(
    val amount: String,
    val decimals: Int,
    val accountKeys: String,
    val payer: String?,
    val slot: Long,
    val position: Int,
    val blockTime: String?,
    val confirmation: String,
    val foundVia: String,
)

@Entity(tableName = "transfers", primaryKeys = ["signature", "recipient", "mint", "associated"])
data class TransferRow(
    val signature: String,
    val recipient: String,
    val mint: String,
    val associated: Boolean,
    @androidx.room3.Embedded val columns: TransferColumns,
)

@Entity(tableName = "vanished", primaryKeys = ["signature", "recipient", "mint", "associated"])
data class VanishedRow(
    val signature: String,
    val recipient: String,
    val mint: String,
    val associated: Boolean,
    @androidx.room3.Embedded val columns: TransferColumns,
)

@Entity(tableName = "histories")
data class HistoryRow(
    @PrimaryKey val address: String,
    val cursor: String?,
    val readOrder: Long,
    val cursorSlot: Long,
    val resumeBefore: String?,
    val resumeNewestSlot: Long?,
    val resumeNextCursor: String?,
    val resumeNextCursorSlot: Long?,
    val resumeSlot: Long?,
    val resumeRankInSlot: Int?,
)

@Entity(tableName = "refunds", indices = [Index("transferSignature")])
data class RefundRow(
    @PrimaryKey val id: String,
    val orderId: String,
    val transferSignature: String,
    val transferRecipient: String,
    val destination: String,
    val baseUnits: String,
    val decimals: Int,
    val lastValidBlockHeight: Long,
    val createdAt: String,
    val state: String,
    val signature: String?,
    val signed: ByteArray?,
    val verified: Boolean,
    val expired: Boolean,
)

@Dao
interface OrderDao {
    @Query("SELECT * FROM orders")
    suspend fun all(): List<OrderRow>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: OrderRow)
}

@Dao
interface ScanDao {
    @Query("SELECT * FROM transfers")
    suspend fun transfers(): List<TransferRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: TransferRow)

    @Query(
        "DELETE FROM transfers WHERE signature = :signature AND recipient = :recipient " +
            "AND mint = :mint AND associated = :associated",
    )
    suspend fun delete(
        signature: String,
        recipient: String,
        mint: String,
        associated: Boolean,
    )

    @Query("SELECT * FROM vanished")
    suspend fun vanished(): List<VanishedRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putVanished(row: VanishedRow)

    @Query(
        "DELETE FROM vanished WHERE signature = :signature AND recipient = :recipient " +
            "AND mint = :mint AND associated = :associated",
    )
    suspend fun deleteVanished(
        signature: String,
        recipient: String,
        mint: String,
        associated: Boolean,
    )

    @Query("SELECT * FROM histories WHERE address = :address")
    suspend fun history(address: String): HistoryRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: HistoryRow)
}

@Dao
interface RefundDao {
    @Query("SELECT * FROM refunds")
    suspend fun all(): List<RefundRow>

    @Query("SELECT * FROM refunds WHERE transferSignature = :signature AND transferRecipient = :recipient")
    suspend fun of(
        signature: String,
        recipient: String,
    ): List<RefundRow>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: RefundRow)

    @Query(
        "UPDATE refunds SET state = 'Signed', signature = :signature, signed = :signed, verified = :verified " +
            "WHERE id = :id AND state = 'Signing'",
    )
    suspend fun markSigned(
        id: String,
        signature: String,
        signed: ByteArray?,
        verified: Boolean,
    ): Int

    @Query(
        "UPDATE refunds SET state = 'Undetermined', signature = COALESCE(:signature, signature) " +
            "WHERE id = :id AND state IN ('Signing', 'Signed', 'Undetermined')",
    )
    suspend fun markUndetermined(
        id: String,
        signature: String?,
    )

    @Query("UPDATE refunds SET expired = 1 WHERE id = :id AND state = 'Undetermined'")
    suspend fun markExpired(id: String)

    @Query("UPDATE refunds SET state = 'Landed', signature = :signature WHERE id = :id AND state != 'Landed'")
    suspend fun land(
        id: String,
        signature: String,
    )

    @Query("UPDATE refunds SET state = :state WHERE id = :id AND state IN ('Reported', 'Dismissed')")
    suspend fun correct(
        id: String,
        state: String,
    )

    @Query("UPDATE refunds SET state = :state WHERE id = :id AND state IN ('Signing', 'Signed', 'Undetermined')")
    suspend fun close(
        id: String,
        state: String,
    )
}

@Database(
    entities = [OrderRow::class, TransferRow::class, VanishedRow::class, HistoryRow::class, RefundRow::class],
    version = 1,
)
abstract class ArrivalsDatabase : RoomDatabase() {
    abstract fun orders(): OrderDao

    abstract fun scan(): ScanDao

    abstract fun refunds(): RefundDao
}
