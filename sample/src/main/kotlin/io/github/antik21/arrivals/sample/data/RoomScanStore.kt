package io.github.antik21.arrivals.sample.data

import androidx.room3.withWriteTransaction
import io.github.antik21.arrivals.scan.ScanStore

class RoomScanStore(
    private val database: ArrivalsDatabase,
) : ScanStore {
    private val dao = database.entries()

    override suspend fun read(): Map<String, String> = dao.all().associate { it.key to it.value }

    // Row by row: one IN (…) over thousands of keys would pass SQLite's limit on variables.
    override suspend fun write(changes: Map<String, String?>) {
        database.withWriteTransaction {
            changes.forEach { (key, value) ->
                if (value == null) dao.delete(key) else dao.put(EntryRow(key, value))
            }
        }
    }
}
