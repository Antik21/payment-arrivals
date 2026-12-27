package io.github.antik21.arrivals.sample.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.AmountText
import io.github.antik21.arrivals.sample.designsystem.BodyText
import io.github.antik21.arrivals.sample.designsystem.CaptionText
import io.github.antik21.arrivals.sample.designsystem.EmptyState
import io.github.antik21.arrivals.sample.designsystem.ErrorState
import io.github.antik21.arrivals.sample.designsystem.ListRow
import io.github.antik21.arrivals.sample.designsystem.LoadingState
import io.github.antik21.arrivals.sample.designsystem.PrimaryButton
import io.github.antik21.arrivals.sample.designsystem.RecordList
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.designsystem.StatusBadge
import io.github.antik21.arrivals.sample.designsystem.Tone
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.ui.OrderStatusBadge

data class HistoryActions(
    val onBack: () -> Unit,
    val onOpen: (orderId: String) -> Unit,
    val onRetry: () -> Unit,
    val onNewRequest: () -> Unit,
)

@Composable
fun HistoryScreen(
    state: HistoryUi,
    actions: HistoryActions,
    modifier: Modifier = Modifier,
) {
    ScreenFrame(stringResource(R.string.history_title), modifier.testTag(TestTags.HISTORY_SCREEN), actions.onBack) {
        when (state) {
            HistoryUi.Loading -> {
                LoadingState(stringResource(R.string.loading))
            }

            HistoryUi.Failed -> {
                ErrorState(stringResource(R.string.history_failed), stringResource(R.string.history_failed_message)) {
                    PrimaryButton(
                        stringResource(R.string.action_retry),
                        actions.onRetry,
                        Modifier.testTag(TestTags.RETRY),
                    )
                }
            }

            is HistoryUi.Content -> {
                if (state.orders.isEmpty()) {
                    EmptyState(stringResource(R.string.history_empty), stringResource(R.string.history_empty_message)) {
                        PrimaryButton(
                            stringResource(R.string.request_new),
                            actions.onNewRequest,
                            Modifier.testTag(TestTags.NEW_REQUEST),
                        )
                    }
                } else {
                    Orders(state.orders, actions.onOpen)
                }
            }
        }
    }
}

@Composable
private fun Orders(
    orders: List<OrderRowUi>,
    onOpen: (String) -> Unit,
) {
    RecordList(
        orders,
        key = { it.orderId },
        header = { index -> orders[index].day.takeIf { index == 0 || it != orders[index - 1].day } },
    ) { order ->
        Order(order, onOpen)
    }
}

@Composable
private fun Order(
    order: OrderRowUi,
    onOpen: (String) -> Unit,
) {
    val attention = order.needsAttention()
    val attentionLabel = stringResource(R.string.history_attention)
    ListRow(
        onClick = { onOpen(order.orderId) },
        onClickLabel = stringResource(R.string.history_open),
        modifier =
            Modifier
                .testTag(TestTags.order(order.orderId))
                .semantics { if (attention) stateDescription = attentionLabel },
        attention = attention,
    ) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            AmountText(order.amount.value, order.amount.symbol)
            CaptionText(order.time)
        }
        order.label?.let { CaptionText(it) }
        order.note?.let { BodyText(it, brief = true) }
        OrderStatusBadge(order.status, check = order.check)
        if (order.issueCount > 0) {
            StatusBadge(
                pluralStringResource(R.plurals.issue_count, order.issueCount, order.issueCount),
                R.drawable.ic_issue,
                Tone.Caution,
            )
        }
    }
}
