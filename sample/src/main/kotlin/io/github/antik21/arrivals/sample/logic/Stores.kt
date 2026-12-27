package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.ScanStore

interface OrderStore {
    suspend fun all(): List<PaymentOrder>

    /** Throws when the order was not saved, also for an id or reference already used. */
    suspend fun add(order: PaymentOrder)
}

/** The library's store plus the record of transfers that stopped counting. */
interface PaymentStore : ScanStore {
    /** Transfers seen before finality that no longer count; one disappears from here when it returns. */
    suspend fun vanished(): List<ObservedTransfer>
}

interface Settings {
    var receivingAddress: Address?
}
