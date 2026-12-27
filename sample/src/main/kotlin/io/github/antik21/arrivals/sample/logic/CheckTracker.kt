package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.reconcile.OrderStatus
import java.time.Duration
import java.time.Instant

/** Failures in a row after which an order counts as not checkable (ADR 0015). */
const val FAILED_AFTER = 3

/** Without an answer for this long an order counts as not checkable, whatever happened in between. */
val CHECK_LIMIT: Duration = Duration.ofSeconds(30)

/** [basis] identifies the transfers the status came from; other transfers make it void. */
data class Known(
    val status: OrderStatus,
    val basis: Set<String>,
)

/** How checking one order has gone while this process has been watching. */
data class CheckState(
    /** Set for an order created by this process and never checked: its code has not been out for long. */
    val freshSince: Instant? = null,
    val known: Known? = null,
    val failures: Int = 0,
    val checkedAt: Instant? = null,
    /** Set while an answer is awaited about an order with none to show. */
    val waitingSince: Instant? = null,
    /** [CHECK_LIMIT], more where rounds are known to take long. */
    val limit: Duration = CHECK_LIMIT,
) {
    fun succeeded(
        status: OrderStatus,
        basis: Set<String>,
        now: Instant,
        limit: Duration = CHECK_LIMIT,
    ) = CheckState(known = Known(status, basis), checkedAt = now, limit = limit)

    fun failed() = copy(failures = failures + 1)

    // In either direction: a clock set back must not keep a code on screen.
    fun overdue(now: Instant): Boolean {
        val since = checkedAt ?: freshSince ?: waitingSince ?: return false
        return Duration.between(since, now).abs() > limit
    }

    fun unverifiable(now: Instant): Boolean = failures >= FAILED_AFTER || overdue(now)

    fun resumed(now: Instant): CheckState {
        val fresh = checkedAt ?: freshSince
        return if (fresh == null || overdue(now)) CheckState(waitingSince = now) else this
    }
}
