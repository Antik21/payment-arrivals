package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

private const val OWN_REFERENCE =
    "This is the reference of one of your orders, not a wallet: money sent there is lost."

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
    private val time: TimeSource,
    private val newId: () -> String,
    private val changed: suspend () -> Unit = {},
    private val orders: suspend () -> List<PaymentOrder> = { emptyList() },
    private val transfers: suspend () -> List<ObservedTransfer> = { emptyList() },
) {
    private val verified = mutableMapOf<String, Instant>()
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
        refunded: TokenAmount,
        unchecked: Boolean = false,
    ): RefundAttempt {
        if (!busy.compareAndSet(false, true)) return RefundAttempt.Busy
        try {
            return mutex.withLock { sendLocked(order, transfer, amount, destination, refunded, unchecked) }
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
        refunded: TokenAmount,
        unchecked: Boolean,
    ): RefundAttempt {
        val key = TransferKey(transfer.signature, transfer.recipient)
        if (store.all().open(key) != null) return RefundAttempt.AlreadyOpen
        // What an earlier attempt sent after all must be counted before the wallet can be asked again.
        val counted = landed(order.id)
        val history = lookout.checkAll(order.id)
        // Whatever the search brought changes what is owed, also when it belongs to another payment of the order.
        if (landed(order.id) != counted || store.all().settled(key) != refunded.baseUnits) return RefundAttempt.Outdated
        if (history == Sighting.NotFinal) return RefundAttempt.NotFinalYet
        if (history != Sighting.Nothing && !unchecked) return RefundAttempt.Unchecked
        val built =
            try {
                chain.build(order, transfer, amount, refunded, destination)
            } catch (e: RefundException.AddressRequired) {
                return RefundAttempt.AddressRequired(e.message.orEmpty())
            } catch (_: RefundException.NotRefundable) {
                return RefundAttempt.NotRefundable
            } catch (_: IOException) {
                return RefundAttempt.NodeUnavailable
            }
        // The library refuses this order's reference; the others it cannot know about.
        if (orders().any { it.reference == built.destinationOwner }) return RefundAttempt.AddressRequired(OWN_REFERENCE)
        val record =
            RefundRecord(
                id = newId(),
                orderId = order.id,
                transfer = key,
                destination = built.destinationOwner,
                amount = built.amount,
                lastValidBlockHeight = built.lastValidBlockHeight,
                createdAt = time.now(),
            )
        if (!store.reserve(record, transfer.amount)) return RefundAttempt.AlreadyOpen
        changed()
        return sign(record.id, built, order.recipient)
    }

    private suspend fun landed(orderId: String): Set<String> =
        store
            .all()
            .filter { it.orderId == orderId && it.state == RefundState.Landed }
            .map { it.id }
            .toSet()

    private suspend fun sign(
        id: String,
        built: RefundTransaction,
        account: Address,
    ): RefundAttempt {
        val answer =
            try {
                wallet.sign(built.transaction, account)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SignResult.Unanswered(WalletProblem.Failed)
            }
        return when (answer) {
            is SignResult.Signed -> {
                submit(id, built, answer.transaction)
            }

            is SignResult.Sent -> {
                store.markSigned(id, answer.signature, signed = null, verified = false)
                RefundAttempt.Sent(answer.signature)
            }

            is SignResult.NotSigned -> {
                store.close(id, RefundState.Void)
                RefundAttempt.Refused(answer.problem)
            }

            is SignResult.Unanswered -> {
                store.markUndetermined(id)
                RefundAttempt.Unanswered(answer.problem)
            }
        }
    }

    private suspend fun submit(
        id: String,
        built: RefundTransaction,
        signed: ByteArray,
    ): RefundAttempt {
        if (!isSignedCopy(built.transaction, signed)) {
            store.markUndetermined(id, runCatching { transactionSignature(signed) }.getOrNull())
            return RefundAttempt.ChangedByWallet
        }
        val signature =
            runCatching { transactionSignature(signed) }.getOrNull() ?: run {
                store.markUndetermined(id)
                return RefundAttempt.ChangedByWallet
            }
        // Stored before sending: whatever reaches the network can then be asked about.
        if (!store.markSigned(id, signature, signed, verified = true)) return RefundAttempt.AlreadyOpen
        return try {
            chain.send(signed)
            RefundAttempt.Sent(signature)
        } catch (_: IOException) {
            RefundAttempt.NotAccepted(signature)
        }
    }

    /** Asks about every open refund. Does nothing while a refund is being made. */
    suspend fun resolve() {
        if (!mutex.tryLock()) return
        var touched = false
        try {
            val records = store.all()
            records.filter { it.state.isOpen }.forEach { touched = resolve(it) || search(it.id) || touched }
            records.filter { it.state.isStated }.forEach { touched = verify(it) || search(it.id) || touched }
        } finally {
            mutex.unlock()
        }
        if (touched) changed()
    }

    private suspend fun resolve(record: RefundRecord): Boolean {
        val signature = record.signature
        // Past its window a landed or failed answer may still come, but not soon; with no signature, none will.
        if (record.state == RefundState.Undetermined && record.expired) {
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
        if (record.verified || !isWatched(record) || !lookout.due(record)) return false
        lookout.look(record)
        return true
    }

    private fun isWatched(record: RefundRecord): Boolean {
        if (record.state == RefundState.Signing) return false
        val recent = Duration.between(record.createdAt, time.now()) < STATED_WATCH
        return record.state.isOpen || (record.state.isStated && recent)
    }

    // What a person said is held against the chain until it gives a definite answer.
    private suspend fun verify(record: RefundRecord): Boolean {
        val signature = record.signature ?: return false
        val last = verified[record.id]
        if (last != null && Duration.between(last, time.now()) < RECHECK_STATED) return false
        verified[record.id] = time.now()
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
        if (record.state == RefundState.Signing) store.markUndetermined(record.id)
        val outcome = ask(NO_SIGNATURE, record)
        val dead = outcome != null && outcome != TransactionOutcome.StillPossible
        if (dead && !record.expired) store.markExpired(record.id)
        return record.state == RefundState.Signing || (dead && !record.expired)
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
        val outcome =
            try {
                recovery.outcome(signature, record.lastValidBlockHeight)
            } catch (_: IOException) {
                null
            }
        val stuck = outcome == null || (outcome == TransactionOutcome.StillPossible && isOld(record))
        if (record.state.isOpen) lookout.note(record.id, RefundNote.Offline, stuck)
        return outcome
    }

    private fun isOld(record: RefundRecord) = Duration.between(record.createdAt, time.now()) >= STUCK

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
