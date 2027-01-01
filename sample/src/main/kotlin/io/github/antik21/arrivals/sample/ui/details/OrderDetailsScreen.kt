package io.github.antik21.arrivals.sample.ui.details

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.ErrorState
import io.github.antik21.arrivals.sample.designsystem.FactGroup
import io.github.antik21.arrivals.sample.designsystem.Field
import io.github.antik21.arrivals.sample.designsystem.Headline
import io.github.antik21.arrivals.sample.designsystem.IssueNotice
import io.github.antik21.arrivals.sample.designsystem.KeyFact
import io.github.antik21.arrivals.sample.designsystem.LoadingState
import io.github.antik21.arrivals.sample.designsystem.PayeeLabel
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.ScrollingContent
import io.github.antik21.arrivals.sample.designsystem.SecondaryButton
import io.github.antik21.arrivals.sample.designsystem.SectionTitle
import io.github.antik21.arrivals.sample.designsystem.TotalAmount
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.OrderStatusStage
import io.github.antik21.arrivals.sample.ui.request.Vanished
import kotlinx.coroutines.launch

data class OrderDetailsActions(
    val onBack: () -> Unit,
    val onShareReceipt: (text: String) -> Unit,
    val onStartRefund: (transferSignature: String) -> Unit,
    val refund: RefundActions,
    val onCopy: (value: String) -> Unit,
    val onDismissRefund: (refundId: String) -> Unit = {},
    val onReportRefundSent: (refundId: String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onShowCode: () -> Unit = {},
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
                LoadFailed(actions.onRetry)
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
        OrderStatusStage(order.status, check = order.check)
        Vanished(order.vanished, order.noticeUnsaved)
        if (order.canShowCode) {
            SecondaryButton(
                stringResource(R.string.details_show_code),
                actions.onShowCode,
                Modifier.testTag(TestTags.DETAILS_SHOW_CODE),
            )
        }
        if (order.formClosed) {
            IssueNotice(
                stringResource(R.string.refund_not_sent),
                stringResource(R.string.refund_form_closed),
                Modifier.testTag(TestTags.FORM_CLOSED),
            )
        }
        val places = remember { mutableMapOf<String, BringIntoViewRequester>() }
        val scope = rememberCoroutineScope()
        order.issues.forEach { issue ->
            Issue(issue) { transfer -> scope.launch { places[transfer]?.bringIntoView() } }
        }
        SectionTitle(stringResource(R.string.details_transfers))
        if (order.transfers.isEmpty() && order.check != CheckUi.Rechecking) {
            // An unread history must not look like an empty one.
            val empty =
                if (order.status == OrderStatusUi.Unknown) {
                    R.string.details_transfers_unread
                } else {
                    R.string.details_no_transfers
                }
            CaptionText(stringResource(empty), Modifier.testTag(TestTags.NO_TRANSFERS))
        }
        val open = OpenRefundActions(actions.onDismissRefund, actions.onReportRefundSent)
        // Keyed, so that an open dialog stays with its transfer when the list changes.
        order.transfers.forEach {
            key(it.signature, it.payment, it.amount.symbol) {
                // "Show the choices" of an issue leads to the row that can be refunded.
                val choices =
                    remember(it.signature) {
                        if (it.payment) places.getOrPut(it.signature) { BringIntoViewRequester() } else null
                    }
                Transfer(
                    it,
                    actions.onCopy,
                    onRefund = { actions.onStartRefund(it.signature) },
                    open,
                    transferMark(it, order.issues),
                    choices?.let { place -> Modifier.bringIntoViewRequester(place) } ?: Modifier,
                )
            }
        }
        order.unread.forEach { key(it.signature) { UnreadPayment(it, actions.onCopy, open) } }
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

@Composable
internal fun LoadFailed(onRetry: () -> Unit) {
    ErrorState(stringResource(R.string.details_failed), stringResource(R.string.details_failed_message)) {
        SecondaryButton(stringResource(R.string.action_retry), onRetry, Modifier.testTag(TestTags.RETRY))
    }
}
