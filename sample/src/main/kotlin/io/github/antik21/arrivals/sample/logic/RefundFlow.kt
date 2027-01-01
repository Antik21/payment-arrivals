package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.TransactionOutcome
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

private val RECHECK_STATED: Duration = Duration.ofMinutes(1)

// A blockhash lives about two minutes and nodes index within a few more: an hour is a wide margin for a refund
// said not sent. What shows up later is still counted before any new refund.
private val STATED_WATCH: Duration = Duration.ofHours(1)

private val EXPIRED_FRESH: Duration = Duration.ofHours(1)
private val EXPIRED_PACE: Duration = Duration.ofMinutes(1)
private val EXPIRED_LATE_PACE: Duration = Duration.ofMinutes(10)

// The window closes within a few minutes; a node that still cannot answer then is stuck or far behind.
private val STUCK: Duration = Duration.ofMinutes(5)

// No transaction has this signature, so the outcome only says whether the blockhash is dead by chain height.
private val NO_SIGNATURE = "1".repeat(64)

/** One refund at a time, recorded before the wallet is opened. */
class RefundFlow(
    private val store: RefundStore,
    private val chain: RefundChain,
    private val recovery: RefundRecovery,
    private val wallet: Wallet,
    private val time: Clock,
    private val newId: () -> String,
    private val changed: suspend () -> Unit = {},
    private val orders: suspend () -> List<PaymentOrder> = { emptyList() },
    private val transfers: suspend () -> List<ObservedTransfer> = { emptyList() },
) {
    private val verified = mutableMapOf<String, Instant>()
    private val signing = RefundSigning(store, chain, wallet)
    private val lookout = RefundLookout(store, recovery, orders, time, newId, transfers)
    private val expired = Pace(time, EXPIRED_FRESH, EXPIRED_PACE, EXPIRED_LATE_PACE)
    val notes: StateFlow<Map<String, Set<RefundNote>>> = lookout.notes
    private val busy = AtomicBoolean()

    // Held while the wallet is open: whoever holds it knows that no session of an open record is alive.
    private val mutex = Mutex()

    suspend fun send(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        destination: Address?,
        /** [history] of the order as the person saw it. */
        seen: String,
        unchecked: Boolean = false,
        /** The person saw the order's damaged records and refunds all the same. */
        acceptDamaged: Boolean = false,
    ): RefundAttempt {
        if (!busy.compareAndSet(false, true)) return RefundAttempt.Busy
        try {
            return mutex.withLock { sendLocked(order, transfer, amount, destination, seen, unchecked, acceptDamaged) }
        } finally {
            busy.set(false)
            changed()
        }
    }

    private suspend fun sendLocked(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        destination: Address?,
        seen: String,
        unchecked: Boolean,
        acceptDamaged: Boolean,
    ): RefundAttempt {
        val key = TransferKey(transfer.signature.base58, transfer.recipient)
        if (store.all().open(key) != null) return RefundAttempt.AlreadyOpen
        if (!acceptDamaged && store.all().damaged(order.id).isNotEmpty()) return RefundAttempt.Damaged
        // The excess is the order's: whatever changed any of its refunds, before or by the search, changes what is owed.
        if (store.all().history(order.id) != seen) return RefundAttempt.Outdated
        // What an earlier attempt sent after all must be counted before the wallet can be asked again.
        val found = lookout.checkAll(order.id)
        val records = store.all()
        if (records.history(order.id) != seen) return RefundAttempt.Outdated
        if (found == Sighting.NotFinal) return RefundAttempt.NotFinalYet
        if (found != Sighting.Nothing && !unchecked) return RefundAttempt.Unchecked
        val refunded = TokenAmount(records.settled(key), transfer.amount.decimals)
        val built =
            try {
                chain.build(order, transfer, amount, refunded, destination)
            } catch (e: RefundException.AddressRequired) {
                return RefundAttempt.AddressRequired(e.reason)
            } catch (e: RefundException.NotRefundable) {
                return RefundAttempt.NotRefundable(e.reason)
            } catch (_: IOException) {
                return RefundAttempt.NodeUnavailable
            } catch (e: Exception) {
                rethrowOurCancellation(e)
                Faults.report(e)
                return RefundAttempt.NodeUnavailable
            }
        // The library refuses this order's reference; the others it cannot know about.
        if (orders().any { it.reference == built.destinationOwner }) {
            return RefundAttempt.AddressRequired(RefundException.Reason.OrderReference)
        }
        val record =
            RefundRecord(
                id = newId(),
                orderId = order.id,
                transfer = key,
                destination = built.destinationOwner,
                amount = built.amount,
                lastValidBlockHeight = built.lastValidBlockHeight,
                createdAt = time.instant(),
            )
        // Not stored, not asked: the wallet opens only for a refund that will be remembered.
        val reserved =
            answerOrNull { store.reserve(record, transfer.amount) } ?: return RefundAttempt.NotSaved(signed = false)
        if (!reserved) return RefundAttempt.AlreadyOpen
        changed()
        return signing.signAndSend(record.id, built, order.recipient)
    }

    /** Asks about every open refund. Does nothing while a refund is being made. */
    suspend fun resolve() {
        if (!mutex.tryLock()) return
        var touched = false
        try {
            val records = store.all()
            // Each on its own: a record that breaks the check must not keep the others unasked.
            records.filter { it.state.isOpen }.forEach {
                val checked = answerOrNull { resolve(it) }
                if (checked == null) lookout.note(it.id, RefundNote.CheckFailed, true)
                val searched = if (checked == false) answerOrNull { search(it.id) } else false
                touched = (checked != false) || (searched != false) || touched
            }
            records.filter { it.state.isStated }.forEach {
                touched = (answerOrNull { verify(it) || search(it.id) } ?: true) || touched
            }
        } finally {
            mutex.unlock()
        }
        if (touched) changed()
    }

    private suspend fun resolve(record: RefundRecord): Boolean {
        val signature = record.signature
        // Past its window a landed or failed answer may still come, but not soon; with no signature, none will.
        if (record.state == RefundState.Undetermined && record.expired) {
            // Never asked about again, so nothing later would take back that a check of it failed.
            if (signature == null) lookout.note(record.id, RefundNote.CheckFailed, false)
            if (signature == null || !expired.due(record.id, record.createdAt)) return false
            expired.ran(record.id)
        }
        if (signature == null) return resolveUnsigned(record)
        val outcome = ask(signature, record) ?: return false
        when (outcome) {
            TransactionOutcome.Landed -> {
                store.close(record.id, RefundState.Landed)
            }

            TransactionOutcome.Failed -> {
                // A wallet that changed the transaction may have sent another one than the one that failed.
                if (!record.verified) {
                    val sighting = if (lookout.due(record)) lookout.look(record, fromNewest = true) else null
                    if (sighting == Sighting.Landed) return true
                    if (sighting != Sighting.Nothing) return expire(record)
                }
                store.close(record.id, RefundState.Failed)
            }

            // A wallet that sent by itself may have changed the blockhash, so the height proves nothing.
            TransactionOutcome.DidNotLand -> {
                if (record.verified) store.close(record.id, RefundState.Void) else return expire(record)
            }

            TransactionOutcome.Undetermined -> {
                return expire(record)
            }

            TransactionOutcome.StillPossible -> {
                if (record.verified) record.signed?.let { resend(it) }
                return false
            }
        }
        return true
    }

    // What no signature of ours bounds may still be found by what it says.
    private suspend fun search(id: String): Boolean {
        val record = store.all().firstOrNull { it.id == id } ?: return false
        // Also one whose signature was lost to damage, and a search that failed, whatever signed it.
        val unsigned = !record.verified || record.signature == null
        val wanted = unsigned || lookout.has(id, RefundNote.SearchFailed)
        if (!wanted || !isWatched(record) || !lookout.due(record)) return false
        lookout.look(record)
        return true
    }

    private fun isWatched(record: RefundRecord): Boolean {
        if (record.state == RefundState.Signing) return false
        val recent = Duration.between(record.createdAt, time.instant()) < STATED_WATCH
        return record.state.isOpen || (record.state.isStated && recent)
    }

    // What a person said is held against the chain until it gives a definite answer.
    private suspend fun verify(record: RefundRecord): Boolean {
        val signature = record.signature ?: return false
        val last = verified[record.id]
        if (last != null && Duration.between(last, time.instant()) < RECHECK_STATED) return false
        verified[record.id] = time.instant()
        val state =
            when (ask(signature, record)) {
                TransactionOutcome.Landed -> {
                    RefundState.Landed
                }

                TransactionOutcome.Failed -> {
                    RefundState.Failed
                }

                // Not there, against the person's word: without our own blockhash that is doubt, not proof.
                TransactionOutcome.DidNotLand -> {
                    if (record.state != RefundState.Reported) return false
                    if (record.verified) RefundState.Void else RefundState.Undetermined
                }

                else -> {
                    return false
                }
            }
        store.correct(record.id, state)
        return true
    }

    // The process died with the wallet open, or the wallet gave nothing back.
    private suspend fun resolveUnsigned(record: RefundRecord): Boolean {
        // Also a signed one whose stored signature can no longer be read.
        if (record.state != RefundState.Undetermined) store.markUndetermined(record.id)
        val outcome = ask(NO_SIGNATURE, record)
        val dead = outcome != null && outcome != TransactionOutcome.StillPossible
        if (dead && !record.expired) store.markExpired(record.id)
        return record.state != RefundState.Undetermined || (dead && !record.expired)
    }

    private suspend fun expire(record: RefundRecord): Boolean {
        if (record.state == RefundState.Undetermined && record.expired) return false
        store.markUndetermined(record.id)
        store.markExpired(record.id)
        return true
    }

    private suspend fun ask(
        signature: String,
        record: RefundRecord,
    ): TransactionOutcome? {
        var broke = false
        val outcome =
            try {
                recovery.outcome(signature, record.lastValidBlockHeight)
            } catch (_: IOException) {
                null
            } catch (e: Exception) {
                rethrowOurCancellation(e)
                Faults.report(e)
                broke = true
                null
            }
        val stuck = outcome == null || (outcome == TransactionOutcome.StillPossible && isOld(record))
        if (outcome != null) lookout.note(record.id, RefundNote.Checked, true)
        if (record.state.isOpen) {
            lookout.note(record.id, RefundNote.Offline, stuck && !broke)
            if (broke || outcome != null) lookout.note(record.id, RefundNote.CheckFailed, broke)
        }
        return outcome
    }

    private fun isOld(record: RefundRecord) = Duration.between(record.createdAt, time.instant()) >= STUCK

    private suspend fun resend(signed: ByteArray) {
        try {
            chain.send(signed)
        } catch (_: IOException) {
            // The next round asks again.
        }
    }

    /**
     * The person's statement that no money left, for a refund nobody can tell about.
     * Refused while the chain may still take the transaction.
     */
    suspend fun dismiss(id: String): DismissAnswer {
        val answer = mutex.withLock { undetermined(id)?.let { dismiss(it) } ?: DismissAnswer.Closed }
        changed()
        return answer
    }

    // The history is searched right before anything is closed on a person's word.
    private suspend fun dismiss(record: RefundRecord): DismissAnswer {
        val told = lookout.has(record.id, RefundNote.HistoryUnread)
        val outcome = ask(record.signature ?: NO_SIGNATURE, record) ?: return DismissAnswer.Unreachable
        if (outcome == TransactionOutcome.StillPossible) {
            return if (isOld(record)) DismissAnswer.Unreachable else DismissAnswer.StillPossible
        }
        when (lookout.look(record, fromNewest = true)) {
            Sighting.Landed -> return DismissAnswer.Landed
            Sighting.NotFinal -> return DismissAnswer.Pending
            Sighting.Unreachable -> return DismissAnswer.Unreachable
            Sighting.Unread -> if (!told) return DismissAnswer.Incomplete
            Sighting.Nothing -> Unit
        }
        val state =
            when {
                record.signature == null -> RefundState.Dismissed
                outcome == TransactionOutcome.Landed -> RefundState.Landed
                outcome == TransactionOutcome.Failed -> RefundState.Failed
                else -> RefundState.Dismissed
            }
        store.close(record.id, state)
        return if (state == RefundState.Landed) DismissAnswer.Landed else DismissAnswer.Closed
    }

    /**
     * The person found the refund in the wallet: it stands, and that amount is not refunded again. Refused when the
     * chain says it has no such transaction or that it failed.
     */
    suspend fun reportSent(id: String): ReportAnswer {
        val answer = mutex.withLock { undetermined(id)?.let { report(it) } ?: ReportAnswer.Taken }
        changed()
        return answer
    }

    private suspend fun report(record: RefundRecord): ReportAnswer {
        val told = lookout.has(record.id, RefundNote.HistoryUnread)
        when (lookout.look(record, fromNewest = true)) {
            Sighting.Landed -> return ReportAnswer.Taken
            Sighting.NotFinal -> return ReportAnswer.Pending
            Sighting.Unreachable -> return ReportAnswer.Unreachable
            Sighting.Unread -> if (!told) return ReportAnswer.Incomplete
            Sighting.Nothing -> Unit
        }
        val outcome = record.signature?.let { ask(it, record) }
        if (outcome == TransactionOutcome.DidNotLand) return ReportAnswer.NotOnChain
        val state =
            when (outcome) {
                TransactionOutcome.Failed -> RefundState.Failed
                TransactionOutcome.Landed -> RefundState.Landed
                else -> RefundState.Reported
            }
        store.close(record.id, state)
        return if (state == RefundState.Failed) ReportAnswer.NotOnChain else ReportAnswer.Taken
    }

    private suspend fun undetermined(id: String): RefundRecord? =
        store.all().firstOrNull { it.id == id && it.state == RefundState.Undetermined }
}
