package io.github.antik21.arrivals.sample

import androidx.room3.Room
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.databaseName
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DatabaseNameTest {
    /** An earlier debug build left a version 1 file with another schema under the name it used. */
    @Test
    fun aDatabaseOfAnEarlierBuildIsNotOpened() =
        runBlocking<Unit> {
            val context = RuntimeEnvironment.getApplication()
            val old = context.getDatabasePath("arrivals-EtWTRABZ.db").apply { parentFile!!.mkdirs() }
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(old, null).use {
                it.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
                it.execSQL("INSERT INTO room_master_table VALUES(42, 'earlier')")
                it.version = 1
            }

            val database =
                Room
                    .databaseBuilder(context, ArrivalsDatabase::class.java, databaseName("EtWTRABZaYq6"))
                    .build()

            assertEquals(emptyList(), database.refunds().all())
            database.close()
        }
}
