package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ErrorState
import io.github.antik21.arrivals.sample.designsystem.FactGroup
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.Headline
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.LoadingState
import io.github.antik21.arrivals.sample.designsystem.PayeeLabel
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.TotalAmount
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.OrderStatusStage

data class OrderDetailsActions(
    val onBack: () -> Unit,
    val onShareReceipt: (text: String) -> Unit,
    val onStartRefund: (transferSignature: String) -> Unit,
    val refund: RefundActions,
    val onCopy: (value: String) -> Unit,
)

@Immutable
sealed interface OrderDetailsState {
    data object Loading : OrderDetailsState

    data object Failed : OrderDetailsState

    data class Content(
        val order: OrderDetailsUi,
    ) : OrderDetailsState
}

@Composable
fun OrderDetailsScreen(
    state: OrderDetailsState,
    actions: OrderDetailsActions,
    modifier: Modifier = Modifier,
) {
    ScreenFrame(stringResource(R.string.details_title), modifier.testTag(TestTags.DETAILS_SCREEN), actions.onBack) {
        when (state) {
            OrderDetailsState.Loading -> {
                LoadingState(stringResource(R.string.loading))
            }

            OrderDetailsState.Failed -> {
                ErrorState(stringResource(R.string.details_failed), stringResource(R.string.details_failed_message))
            }

            is OrderDetailsState.Content -> {
                Order(state.order, actions)
            }
        }
    }
}

@Composable
private fun Order(
    order: OrderDetailsUi,
    actions: OrderDetailsActions,
) {
    order.refund?.let { RefundForm(it, actions.refund, actions.onCopy) }
    ScrollingContent {
        Headline {
            order.label?.let { PayeeLabel(it) }
            TotalAmount(order.amount.value, order.amount.symbol, Modifier.testTag(TestTags.AMOUNT))
        }
        OrderStatusStage(order.status)
        order.issues.forEach { Issue(it) }
        SectionTitle(stringResource(R.string.details_transfers))
        if (order.transfers.isEmpty()) {
            // An unread history must not look like an empty one.
            val empty =
                if (order.status == OrderStatusUi.Unknown) {
                    R.string.details_transfers_unread
                } else {
                    R.string.details_no_transfers
                }
            CaptionText(stringResource(empty), Modifier.testTag(TestTags.NO_TRANSFERS))
        }
        order.transfers.forEach {
            Transfer(it, actions.onCopy, onRefund = { actions.onStartRefund(it.signature) })
        }
        FactGroup(stringResource(R.string.details_order)) {
            order.note?.let { Field(stringResource(R.string.field_note), it) }
            Field(stringResource(R.string.field_order), order.orderId, isKey = true)
            Field(stringResource(R.string.field_created), order.created)
            Field(stringResource(R.string.field_expires), order.expires)
        }
        FactGroup(stringResource(R.string.details_addresses)) {
            KeyFact(
                stringResource(R.string.field_recipient),
                shortenKey(order.recipient),
                { actions.onCopy(order.recipient) },
                Modifier.testTag(TestTags.COPY_RECIPIENT),
            )
            KeyFact(
                stringResource(R.string.field_reference),
                shortenKey(order.reference),
                { actions.onCopy(order.reference) },
                Modifier.testTag(TestTags.COPY_REFERENCE),
            )
        }
        val receipt = receiptText(order, receiptLabels(order))
        SecondaryButton(
            stringResource(R.string.details_share),
            { actions.onShareReceipt(receipt) },
            Modifier.testTag(TestTags.SHARE_RECEIPT),
        )
        CaptionText(stringResource(R.string.not_fiscal))
    }
}
