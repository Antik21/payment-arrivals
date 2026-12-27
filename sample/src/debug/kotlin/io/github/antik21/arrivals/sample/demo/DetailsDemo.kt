package io.github.antik21.arrivals.sample.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions

/** The real screen with its real sheet: it can be typed into, closed, reopened and rotated. */
@Composable
internal fun DetailsDemo(name: String) {
    val initial = detailsStates[name] ?: detailsStates.getValue("final")
    val start = (initial as? OrderDetailsState.Content)?.order?.refund
    var open by rememberSaveable { mutableStateOf(start != null) }
    var amount by rememberSaveable { mutableStateOf(start?.amount ?: askRefund.amount) }
    var address by rememberSaveable { mutableStateOf(start?.recipient?.address.orEmpty()) }
    var signing by rememberSaveable { mutableStateOf(start?.step == RefundStepUi.InWallet) }

    val template = start ?: askRefund
    val refund: RefundUi =
        template.copy(
            amount = amount,
            recipient =
                if (template.recipient is RefundRecipientUi.Known) {
                    template.recipient
                } else {
                    RefundRecipientUi.Ask(address)
                },
            step = if (signing) RefundStepUi.InWallet else template.step,
        )
    val state =
        if (initial is OrderDetailsState.Content) {
            OrderDetailsState.Content(initial.order.copy(refund = refund.takeIf { open }))
        } else {
            initial
        }
    OrderDetailsScreen(
        state,
        OrderDetailsActions(
            onBack = {},
            onShareReceipt = {},
            onStartRefund = { open = true },
            refund =
                RefundActions(
                    onSignBeyond = {},
                    onAmountChange = { amount = it },
                    onRecipientChange = { address = it },
                    onSign = { signing = true },
                    onClose = { open = false },
                ),
            onCopy = {},
        ),
    )
}
