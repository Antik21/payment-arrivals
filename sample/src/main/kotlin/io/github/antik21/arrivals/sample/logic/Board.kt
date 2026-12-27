package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.scan.ScanReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

val ORDER_LIFETIME: Duration = Duration.ofMinutes(15)

// The next answer is due after a pause and another round like the last one, with this much to spare.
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
    val failed: Boolean,
    val retryAfter: Duration? = null,
    val orders: Int = 0,
)

/** Orders and what is known about them. Statuses come only from the reconciler. */
class Board(
    private val orders: OrderStore,
    private val payments: PaymentStore,
    private val refunds: RefundStore,
    private val scan: suspend (List<PaymentOrder>) -> ScanReport,
    private val factory: OrderFactory,
    private val time: TimeSource,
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
                attempt {
                    val stored = orders.all()
                    val waiting = CheckState(waitingSince = time.now())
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
                    checks = it.checks + (order.id to CheckState(freshSince = order.createdAt)),
                )
        }
        return order
    }

    /** Polling starts again: what was checked long ago is checked anew before it is stated. */
    fun resumed() {
        change { ledger ->
            ledger.copy(checks = ledger.checks.mapValues { it.value.resumed(time.now()) })
        }
    }

    /** The person asked to check again: what could not be checked is being checked, with no code yet. */
    fun recheck() {
        val now = time.now()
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
            val all = attempt { refunds.all() } ?: return
            change { it.copy(refunds = all) }
        }
    }

    suspend fun poll(): PollResult {
        load()
        val ready = current.value as? BoardState.Ready ?: return PollResult(failed = true)
        val scanned = ready.ledger.orders
        // Every order: a paid or expired one can still receive a transfer.
        val started = time.now()
        val report = attempt { scan(scanned) }
        val transfers = attempt { payments.transfers() }
        val vanished = attempt { payments.vanished() }
        val complete =
            if (report == null || transfers == null || vanished == null) {
                emptySet()
            } else {
                scanned.map { it.id }.toSet() - report.incompleteOrders
            }
        change { ledger ->
            val next =
                ledger.copy(
                    transfers = transfers ?: ledger.transfers,
                    vanished = vanished ?: ledger.vanished,
                )
            next.copy(checks = checked(next, scanned, complete, limit(started, scanned.size)))
        }
        val failures = report?.failures.orEmpty()
        return PollResult(
            failed = complete.size < scanned.size || failures.isNotEmpty(),
            retryAfter = failures.filterIsInstance<RpcException.RateLimited>().mapNotNull { it.retryAfter }.maxOrNull(),
            orders = scanned.size,
        )
    }

    private fun checked(
        ledger: Ledger,
        scanned: List<PaymentOrder>,
        complete: Set<String>,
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
                        before.succeeded(results.getValue(order.id).status, ledger.basis(order), now, limit)
                    } else {
                        before.failed()
                    }
                order.id to after
            }
    }

    private fun limit(
        started: Instant,
        count: Int,
    ): Duration {
        val round = minOf(Duration.between(started, time.now()), LONGEST_ROUND_ALLOWED)
        val pause = nextPoll(PollResult(failed = false, orders = count), 0)
        return maxOf(CHECK_LIMIT, pause + round + SPARE)
    }

    private fun change(transform: (Ledger) -> Ledger) {
        current.update { if (it is BoardState.Ready) BoardState.Ready(transform(it.ledger)) else it }
    }

    // A full disk or a broken row is reported on screen rather than ending the process.
    private suspend fun <T : Any> attempt(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
