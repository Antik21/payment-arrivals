package io.github.antik21.arrivals.sample.screen

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.logic.OrderView
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.damaged
import io.github.antik21.arrivals.sample.logic.excess
import io.github.antik21.arrivals.sample.logic.isBeyond
import io.github.antik21.arrivals.sample.logic.refundKey
import io.github.antik21.arrivals.sample.logic.settled
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DamagedRefundUi
import io.github.antik21.arrivals.sample.model.DamagedState
import io.github.antik21.arrivals.sample.present.amountUi

internal fun OrderView.transfer(open: RefundForm): ObservedTransfer? =
    result.transfers.firstOrNull {
        it.refundKey(order) == open.transfer
    }

internal fun OrderView.knownPayer(
    transfer: ObservedTransfer,
    open: RefundForm,
): Address? =
    transfer.payer?.takeIf {
        open.refusal == null && order.reference in transfer.accountKeys && it != order.recipient
    }

internal fun OrderView.left(
    transfer: ObservedTransfer,
    records: List<RefundRecord>,
): ULong {
    val settled = records.settled(TransferKey(transfer.signature.base58, transfer.recipient))
    return if (settled < transfer.amount.baseUnits) transfer.amount.baseUnits - settled else 0uL
}

/** What signing [units] needs its own yes for; null when nothing. */
internal fun OrderView.beyond(
    units: ULong,
    records: List<RefundRecord>,
): BeyondUi? {
    val excess = excess(records)
    val more =
        when {
            !excess.isBeyond(units) -> {
                null
            }

            units <= excess.due -> {
                BeyondUi.NotFinal
            }

            excess.returned == 0uL -> {
                BeyondUi.MoreThanExcess
            }

            else -> {
                BeyondUi.Returned(order.amountUi(TokenAmount(excess.returned, order.token.decimals)).text)
            }
        }
    val damaged = records.damaged(order.id)
    if (damaged.isEmpty()) return more
    val shown =
        damaged.map {
            val state =
                when {
                    it.state.isOpen -> DamagedState.Open
                    it.state == RefundState.Reported -> DamagedState.Stated
                    else -> DamagedState.Sent
                }
            DamagedRefundUi(order.amountUi(it.amount).text, state)
        }
    return BeyondUi.Damaged(shown, more)
}
