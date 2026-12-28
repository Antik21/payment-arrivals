package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration

val ORDER_LIFETIME: Duration = Duration.ofMinutes(15)

// An answer is as old as its round's start: then come the rest of that round, a pause and one more round.
private val SPARE: Duration = Duration.ofSeconds(20)
private val LONGEST_ROUND_ALLOWED: Duration = Duration.ofSeconds(30)

sealed interface BoardState {
    data object Loading : BoardState

    /** Storage could not be read; nothing is known. */
    data object Failed : BoardState

    data class Ready(
        val ledger: Ledger,
    ) : BoardState
}

/** How one round of checking went, for the pace of the next. */
data class PollResult(
    val backOff: Boolean,
    val retryAfter: Duration? = null,
    val orders: Int = 0,
    val failure: NodeFailure = NodeFailure.Other,
    /** The node limited the rate: only the person may ask it sooner than the pause says. */
    val limited: Boolean = retryAfter != null,
)

enum class NodeFailure { Silent, Refusing, Other }

/** Orders and what is known about them. Statuses come only from the reconciler. */
class Board(
    private val orders: OrderStore,
    private val payments: PaymentStore,
    private val refunds: RefundStore,
    private val scan: suspend (List<PaymentOrder>) -> ScanReport,
    private val factory: OrderFactory,
    private val time: TimeSource,
    val uptime: Uptime,
    private val newId: () -> String,
) {
    private val current = MutableStateFlow<BoardState>(BoardState.Loading)
    val state: StateFlow<BoardState> = current

    private val loading = Mutex()

    suspend fun load() {
        loading.withLock {
            if (current.value is BoardState.Ready) return
            current.value = BoardState.Loading
            current.value =
                answerOrNull {
                    val stored = orders.all()
                    val waiting = CheckState(waitingSince = uptime.elapsed())
                    BoardState.Ready(
                        Ledger(
                            stored,
                            payments.transfers(),
                            payments.vanished(),
                            refunds.all(),
                            stored.associate { it.id to waiting },
                        ),
                    )
                } ?: BoardState.Failed
        }
    }

    /**
     * Saves a new order and only then makes it visible.
     *
     * @throws Exception when it could not be saved: no code may be shown for it.
     */
    suspend fun create(
        recipient: Address,
        token: Token,
        amount: String,
        note: String?,
    ): PaymentOrder {
        load()
        val order = factory.create(newId(), recipient, token, amount, ORDER_LIFETIME, message = note)
        orders.add(order)
        change {
            it
                .copy(
                    orders = it.orders + order,
                    checks = it.checks + (order.id to CheckState(freshSince = uptime.elapsed())),
                )
        }
        return order
    }

    /**
     * Polling starts again: what was checked long ago is checked anew before it is stated.
     * True when something was that old.
     */
    fun resumed(): Boolean {
        val now = uptime.elapsed()
        val stale =
            (current.value as? BoardState.Ready)
                ?.ledger
                ?.checks
                ?.values
                ?.any { it.overdue(now) } == true
        change { ledger -> ledger.copy(checks = ledger.checks.mapValues { it.value.resumed(now) }) }
        return stale
    }

    /** The person asked to check again: what could not be checked is being checked, with no code yet. */
    fun recheck() {
        val now = uptime.elapsed()
        change { ledger ->
            ledger.copy(
                checks =
                    ledger.checks.mapValues { (_, state) ->
                        if (state.unverifiable(now)) CheckState(waitingSince = now) else state
                    },
            )
        }
    }

    suspend fun reloadRefunds() {
        // Waits for a load in progress, which may have read the refunds before this change.
        loading.withLock {
            val all = answerOrNull { refunds.all() } ?: return
            change { it.copy(refunds = all) }
        }
    }

    /** Never throws: a round that broke anywhere is a failed check of every order. */
    suspend fun poll(): PollResult = answerOrNull { round() } ?: broken()

    private fun broken(): PollResult {
        change { ledger ->
            ledger.copy(checks = ledger.checks.mapValues { it.value.failed() })
        }
        return PollResult(backOff = true)
    }

    private suspend fun round(): PollResult {
        load()
        val ready = current.value as? BoardState.Ready ?: return PollResult(backOff = true)
        val scanned = ready.ledger.orders
        // Every order: a paid or expired one can still receive a transfer.
        val askedAt = uptime.elapsed()
        val report = answerOrNull { scan(scanned) }
        val transfers = answerOrNull { payments.transfers() }
        val vanished = answerOrNull { payments.vanished() }
        val complete =
            if (report == null || transfers == null || vanished == null) {
                emptySet()
            } else {
                scanned.map { it.id }.toSet() - report.incompleteOrders
            }
        val failures = report?.failures.orEmpty()
        val limited = failures.filterIsInstance<RpcException.RateLimited>()
        // One address the node never answers for must not slow down the checks of all the others.
        val nothing = complete.isEmpty() && (scanned.isNotEmpty() || report == null || failures.isNotEmpty())
        val backOff = limited.isNotEmpty() || nothing
        change { ledger ->
            val next =
                ledger.copy(
                    transfers = transfers ?: ledger.transfers,
                    vanished = vanished ?: ledger.vanished,
                )
            next.copy(checks = checked(next, scanned, complete, askedAt, limit(askedAt, scanned.size, backOff)))
        }
        return PollResult(
            backOff = backOff,
            retryAfter = limited.mapNotNull { it.retryAfter }.maxOrNull(),
            orders = scanned.size,
            failure = failureOf(failures),
            limited = limited.isNotEmpty(),
        )
    }

    // Only a node that said nothing is asked again soon; one that said no is left the long pauses.
    private fun failureOf(failures: List<RpcException>): NodeFailure {
        val refused = failures.any { it is RpcException.RateLimited || it.hasHttpStatus() }
        return when {
            refused -> NodeFailure.Refusing
            failures.isNotEmpty() && failures.all { it is RpcException.Unreachable } -> NodeFailure.Silent
            else -> NodeFailure.Other
        }
    }

    private fun RpcException.hasHttpStatus() = this is RpcException.Unreachable && status != null

    private fun checked(
        ledger: Ledger,
        scanned: List<PaymentOrder>,
        complete: Set<String>,
        askedAt: Duration,
        limit: Duration,
    ): Map<String, CheckState> {
        val now = time.now()
        val incomplete = ledger.orders.map { it.id }.toSet() - complete
        val results = Reconciler.reconcile(ledger.orders, ledger.transfers, now, incomplete).orders
        return ledger.checks +
            scanned.associate { order ->
                val before = ledger.checks[order.id] ?: CheckState()
                val after =
                    if (order.id in complete) {
                        before.succeeded(results.getValue(order.id).status, ledger.basis(order), askedAt, limit)
                    } else {
                        before.failed()
                    }
                order.id to after
            }
    }

    private fun limit(
        started: Duration,
        count: Int,
        backOff: Boolean,
    ): Duration {
        if (backOff) return CHECK_LIMIT
        val round = minOf(uptime.elapsed() - started, LONGEST_ROUND_ALLOWED)
        val pause = nextPoll(PollResult(backOff = false, orders = count), 0)
        return maxOf(CHECK_LIMIT, pause + round.multipliedBy(2) + SPARE)
    }

    private fun change(transform: (Ledger) -> Ledger) {
        current.update { if (it is BoardState.Ready) BoardState.Ready(transform(it.ledger)) else it }
    }
}
