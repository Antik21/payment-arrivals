package io.github.antik21.arrivals.sample.model

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.Tone

/** Mirrors the order statuses of the library, with amounts already formatted. */
@Immutable
sealed interface OrderStatusUi {
    data object AwaitingPayment : OrderStatusUi

    data object Expired : OrderStatusUi

    data class PartiallyPaid(
        val received: String,
        val missing: String,
    ) : OrderStatusUi

    data class Paid(
        val finalized: Boolean,
    ) : OrderStatusUi

    /** The chain could not be read completely. Never present this as unpaid. */
    data object Unknown : OrderStatusUi
}

data class StatusStyle(
    @param:StringRes val label: Int,
    @param:StringRes val explanation: Int,
    @param:DrawableRes val icon: Int,
    val tone: Tone,
)

fun OrderStatusUi.style(): StatusStyle =
    when (this) {
        OrderStatusUi.AwaitingPayment -> {
            StatusStyle(R.string.status_awaiting, R.string.status_awaiting_about, R.drawable.ic_waiting, Tone.Neutral)
        }

        OrderStatusUi.Expired -> {
            StatusStyle(R.string.status_expired, R.string.status_expired_about, R.drawable.ic_expired, Tone.Muted)
        }

        is OrderStatusUi.PartiallyPaid -> {
            StatusStyle(R.string.status_partial, R.string.status_partial_about, R.drawable.ic_partial, Tone.Caution)
        }

        is OrderStatusUi.Paid -> {
            if (finalized) {
                StatusStyle(R.string.status_paid, R.string.status_paid_about, R.drawable.ic_finalized, Tone.Success)
            } else {
                StatusStyle(
                    R.string.status_confirmed,
                    R.string.status_confirmed_about,
                    R.drawable.ic_confirmed,
                    Tone.Progress,
                )
            }
        }

        OrderStatusUi.Unknown -> {
            StatusStyle(R.string.status_unknown, R.string.status_unknown_about, R.drawable.ic_unknown, Tone.Unverified)
        }
    }

/** Money is known to be still due. Unknown is not that: the order may already be paid. */
fun OrderStatusUi.awaitsMoney(): Boolean = this == OrderStatusUi.AwaitingPayment || this is OrderStatusUi.PartiallyPaid

/** Nothing more is expected for this order, so the receiver can move on. */
fun OrderStatusUi.isSettled(): Boolean = this == OrderStatusUi.Expired || this == OrderStatusUi.Paid(finalized = true)

/** The next change comes from the chain, without the receiver doing anything. */
fun OrderStatusUi.isWaiting(): Boolean =
    when (this) {
        OrderStatusUi.AwaitingPayment, is OrderStatusUi.PartiallyPaid -> true
        is OrderStatusUi.Paid -> !finalized
        OrderStatusUi.Expired, OrderStatusUi.Unknown -> false
    }
