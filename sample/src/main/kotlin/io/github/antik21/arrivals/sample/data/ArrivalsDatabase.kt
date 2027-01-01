package io.github.antik21.arrivals.sample.data

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Database(
    entities = [OrderRow::class, RefundRow::class, EntryRow::class, VanishedRow::class],
    version = 2,
)
abstract class ArrivalsDatabase : RoomDatabase() {
    abstract fun orders(): OrderDao

    abstract fun refunds(): RefundDao

    abstract fun entries(): EntryDao

    abstract fun notices(): NoticeDao
}

// Orders, refunds and notices stay. Transfers and positions are read from the chain again.
private val OPAQUE_STORE =
    object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `entries` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                    "PRIMARY KEY(`key`))",
            )
            connection.execSQL("DROP TABLE transfers")
            connection.execSQL("DROP TABLE histories")
        }
    }

fun openDatabase(
    context: Context,
    name: String,
): ArrivalsDatabase =
    Room
        .databaseBuilder(context, ArrivalsDatabase::class.java, name)
        // A rollback journal is synced on every commit: a refund intent must outlive a power cut.
        .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        .addMigrations(OPAQUE_STORE)
        .build()
