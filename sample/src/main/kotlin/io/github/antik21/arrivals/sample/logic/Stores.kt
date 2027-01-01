package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.detect.ObservedTransfer

interface OrderStore {
    suspend fun all(): List<PaymentOrder>

    /** Throws when the order was not saved, also for an id or reference already used. */
    suspend fun add(order: PaymentOrder)
}

/** Transfers that stopped counting, to be told on their orders. */
interface NoticeStore {
    /** Seen before finality and no longer counting; one leaves this list when it returns. */
    suspend fun vanished(): List<ObservedTransfer>

    /** Durable on return, so that [disappeared] may be acknowledged to the library. */
    suspend fun record(
        present: List<ObservedTransfer>,
        disappeared: List<ObservedTransfer>,
    )
}

interface Settings {
    var receivingAddress: Address?
}
