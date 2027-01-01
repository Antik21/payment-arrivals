package io.github.antik21.arrivals.sample.data

import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query

/** The library's entries. The key column keeps SQLite's binary comparison: keys differ by case and spaces. */
@Entity(tableName = "entries")
data class EntryRow(
    @PrimaryKey val key: String,
    val value: String,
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

@Entity(tableName = "vanished", primaryKeys = ["signature", "recipient", "mint", "associated"])
data class VanishedRow(
    val signature: String,
    val recipient: String,
    val mint: String,
    val associated: Boolean,
    @Embedded val columns: TransferColumns,
)

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries")
    suspend fun all(): List<EntryRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: EntryRow)

    @Query("DELETE FROM entries WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Dao
interface NoticeDao {
    @Query("SELECT * FROM vanished")
    suspend fun vanished(): List<VanishedRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun tell(row: VanishedRow)

    @Query(
        "DELETE FROM vanished WHERE signature = :signature AND recipient = :recipient " +
            "AND mint = :mint AND associated = :associated",
    )
    suspend fun returned(
        signature: String,
        recipient: String,
        mint: String,
        associated: Boolean,
    )
}
