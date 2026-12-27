package io.github.antik21.arrivals.sample.ui.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
    RecordList(orders, key = { it.orderId }) { order ->
        ListRow(
            onClick = { onOpen(order.orderId) },
            onClickLabel = stringResource(R.string.history_open),
            modifier = Modifier.testTag(TestTags.order(order.orderId)),
        ) {
            AmountText(order.amount.value, order.amount.symbol)
            order.note?.let { BodyText(it) }
            CaptionText(order.created)
            OrderStatusBadge(order.status)
            if (order.issueCount > 0) {
                CaptionText(pluralStringResource(R.plurals.issue_count, order.issueCount, order.issueCount))
            }
        }
    }
}
