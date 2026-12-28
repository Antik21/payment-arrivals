package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.refund.refundMemo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.time.Duration
import java.time.Instant

enum class Sighting {
    /** The record asked about took a transaction found on chain. */
    Landed,

    /** A match is on chain that is not final, so it is not counted yet. */
    NotFinal,

    /** Nothing for it in the whole history that was asked for, which proves nothing. */
    Nothing,

    /** Nothing for it in the part that was read. */
    Unread,
    Unreachable,
}

private val FRESH: Duration = Duration.ofMinutes(5)
private val FRESH_PACE: Duration = Duration.ofSeconds(30)
private val LATE_PACE: Duration = Duration.ofMinutes(5)

/**
 * Looks on chain for refunds of one transfer, by destination and amount, and counts every finalized transaction
 * exactly once, by its signature. Equal refunds are interchangeable: the oldest record that may be one takes it, so
 * the total is right without anybody saying which is which.
 */
class RefundLookout(
    private val store: RefundStore,
    private val recovery: RefundRecovery,
    private val orders: suspend () -> List<PaymentOrder>,
    private val time: TimeSource,
    private val newId: () -> String,
    private val transfers: suspend () -> List<ObservedTransfer>,
) {
    private val pace = Pace(time, FRESH, FRESH_PACE, LATE_PACE)
    private val resume = mutableMapOf<String, String>()
    private val state = MutableStateFlow(emptyMap<String, Set<RefundNote>>())
    val notes: StateFlow<Map<String, Set<RefundNote>>> = state

    fun has(
        id: String,
        note: RefundNote,
    ): Boolean = note in state.value[id].orEmpty()

    fun note(
        id: String,
        note: RefundNote,
        on: Boolean,
    ) = state.update {
        val next = if (on) it[id].orEmpty() + note else it[id].orEmpty() - note
        if (next.isEmpty()) it - id else it + (id to next)
    }

    fun due(record: RefundRecord): Boolean = pace.due(record.query(), record.createdAt)

    /** One search for [record]. A statement of the person reads [fromNewest], the watch goes on where it stopped. */
    suspend fun look(
        record: RefundRecord,
        fromNewest: Boolean = false,
    ): Sighting {
        val sighting = search(record, fromNewest)
        val landed = store.all().any { it.id == record.id && it.state == RefundState.Landed }
        return if (landed) Sighting.Landed else sighting
    }

    /**
     * Reads the history for every refund ever asked of the order, before another one is offered for signing: the
     * excess is the order's.
     * [Sighting.Nothing] means that it was read completely and all it showed is counted.
     */
    suspend fun checkAll(orderId: String): Sighting {
        val asked = store.all().filter { it.orderId == orderId }.distinctBy { it.query() }
        val seen = asked.map { search(it, fromNewest = true) }
        return listOf(Sighting.NotFinal, Sighting.Unreachable, Sighting.Unread).firstOrNull { it in seen }
            ?: Sighting.Nothing
    }

    // What one search can tell apart: records that agree on it share their results.
    private fun RefundRecord.query() =
        "$orderId ${transfer.signature} ${transfer.recipient.base58} ${destination.base58} ${amount.baseUnits}"

    private suspend fun search(
        record: RefundRecord,
        fromNewest: Boolean,
    ): Sighting {
        val key = record.query()
        pace.ran(key)
        val from = if (fromNewest) null else resume[key]
        val alike = store.all().filter { it.query() == key }
        val result =
            try {
                val query = query(record) ?: return Sighting.Unreachable
                recovery.find(query, from)
            } catch (_: IOException) {
                alike.forEach { note(it.id, RefundNote.Offline, true) }
                return Sighting.Unreachable
            } catch (e: Exception) {
                rethrowOurCancellation(e)
                Faults.report(e)
                alike.forEach { note(it.id, RefundNote.SearchFailed, true) }
                return Sighting.Unreachable
            }
        val next = result.unfinished?.resumeBefore
        if (next == null) resume -= key else resume[key] = next
        val found = (result as? RefundSearch.Found)?.refunds.orEmpty()
        val (final, unfinal) = found.partition { it.confirmation == Confirmation.Finalized }
        try {
            count(record, final)
        } catch (e: Exception) {
            alike.forEach { note(it.id, RefundNote.SearchFailed, true) }
            throw e
        }
        alike.forEach { note(it.id, RefundNote.SearchFailed, false) }
        // A resumed read says nothing about what is newer than its cursor.
        val complete = from == null && result.unfinished == null
        alike.forEach {
            if (it.expired) note(it.id, RefundNote.Offline, false)
            if (complete || result.unfinished != null) note(it.id, RefundNote.HistoryUnread, !complete)
            note(it.id, RefundNote.SeenNotFinal, unfinal.isNotEmpty())
        }
        return when {
            unfinal.isNotEmpty() -> Sighting.NotFinal
            complete -> Sighting.Nothing
            else -> Sighting.Unread
        }
    }

    // Each step leaves a landed record with its signature, so a kill in between is repeated, not doubled.
    private suspend fun count(
        record: RefundRecord,
        found: List<SentRefund>,
    ) {
        val all = store.all().filter { it.orderId == record.orderId }
        val counted = all.filter { it.state == RefundState.Landed }.mapNotNull { it.signature }.toSet()
        val fresh = found.map { it.signature }.filter { it !in counted }.asReversed()
        val owners = fresh.mapNotNull { signature -> all.firstOrNull { it.signature == signature } }
        owners.forEach { store.land(it.id, checkNotNull(it.signature)) }
        // A transaction the app signed can only be itself; any other open or stated record may be any equal one.
        val takers =
            all
                .filter { it.query() == record.query() && !it.verified && it !in owners }
                .filter { it.state.isOpen || it.state.isStated }
                .sortedBy { it.createdAt }
        val owned = owners.map { it.signature }.toSet()
        fresh.filter { it !in owned }.forEachIndexed { index, signature ->
            val taker = takers.getOrNull(index)
            if (taker != null) {
                store.land(taker.id, signature)
            } else {
                store.add(record.landedAs(newId(), signature))
            }
        }
    }

    private suspend fun query(record: RefundRecord): SentRefundQuery? {
        val order = orders().firstOrNull { it.id == record.orderId } ?: return null
        val counted = store.all().filter { it.orderId == record.orderId && it.state == RefundState.Landed }
        return SentRefundQuery(
            sender = order.recipient,
            token = order.token,
            destination = record.destination,
            amount = record.amount,
            memo = refundMemo(order, record.transfer.signature),
            notBefore = notBefore(record),
            exclude = counted.mapNotNull { it.signature }.toSet(),
        )
    }

    // The block time of the refunded transfer: a phone clock that runs fast would hide our own refund and still
    // report a complete read. When it is unknown, the whole history is asked for.
    private suspend fun notBefore(record: RefundRecord): Instant =
        transfers()
            .firstOrNull { it.signature == record.transfer.signature && it.recipient == record.transfer.recipient }
            ?.blockTime ?: Instant.EPOCH

    private fun RefundRecord.landedAs(
        newId: String,
        signature: String,
    ) = RefundRecord(
        id = newId,
        orderId = orderId,
        transfer = transfer,
        destination = destination,
        amount = amount,
        lastValidBlockHeight = lastValidBlockHeight,
        createdAt = createdAt,
        state = RefundState.Landed,
        signature = signature,
    )
}
