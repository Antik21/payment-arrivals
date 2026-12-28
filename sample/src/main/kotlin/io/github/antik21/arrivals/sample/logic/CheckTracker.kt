package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.reconcile.OrderStatus
import java.time.Duration

/** Failures in a row after which an order counts as not checkable (ADR 0015). */
const val FAILED_AFTER = 3

/** Without an answer for this long an order counts as not checkable, whatever happened in between. */
val CHECK_LIMIT: Duration = Duration.ofSeconds(30)

/** [basis] identifies the transfers the status came from; other transfers make it void. */
data class Known(
    val status: OrderStatus,
    val basis: Set<String>,
)

/** How checking one order has gone while this process has been watching. Moments are [Uptime]. */
data class CheckState(
    /** Set for an order created by this process and never checked: its code has not been out for long. */
    val freshSince: Duration? = null,
    val known: Known? = null,
    val failures: Int = 0,
    val checkedAt: Duration? = null,
    /** Set while an answer is awaited about an order with none to show. */
    val waitingSince: Duration? = null,
    /** [CHECK_LIMIT], more where rounds are known to take long. */
    val limit: Duration = CHECK_LIMIT,
) {
    fun succeeded(
        status: OrderStatus,
        basis: Set<String>,
        /** When the round that got the answer started. */
        askedAt: Duration,
        limit: Duration = CHECK_LIMIT,
    ) = CheckState(known = Known(status, basis), checkedAt = askedAt, limit = limit)

    fun failed() = copy(failures = failures + 1, limit = CHECK_LIMIT)

    fun overdue(now: Duration): Boolean {
        val since = checkedAt ?: freshSince ?: waitingSince ?: return false
        return now - since > limit
    }

    fun unverifiable(now: Duration): Boolean = failures >= FAILED_AFTER || overdue(now)

    fun resumed(now: Duration): CheckState {
        val fresh = checkedAt ?: freshSince
        return if (fresh == null || overdue(now)) CheckState(waitingSince = now) else this
    }
}
