package io.github.antik21.arrivals.sample.navigation

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.antik21.arrivals.nfc.PaymentTag
import io.github.antik21.arrivals.sample.Graph
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.ErrorState
import io.github.antik21.arrivals.sample.designsystem.LoadingState
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.screen.DetailsPage
import io.github.antik21.arrivals.sample.screen.DetailsViewModel
import io.github.antik21.arrivals.sample.screen.HistoryViewModel
import io.github.antik21.arrivals.sample.screen.RequestPage
import io.github.antik21.arrivals.sample.screen.RequestViewModel
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.history.HistoryActions
import io.github.antik21.arrivals.sample.ui.history.HistoryScreen
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen

@Composable
private fun PollWhileShown(graph: Graph) {
    LifecycleStartEffect(graph) {
        val watching = graph.poller.acquire()
        onStopOrDispose { watching.close() }
    }
}

/** The tag and the lit screen follow the code on screen: nothing else decides them. */
@Composable
private fun OfferCode(uri: String?) {
    val activity: Activity? = LocalActivity.current
    LifecycleResumeEffect(uri) {
        val publication = uri?.let { runCatching { PaymentTag.publish(it) }.getOrNull() }
        if (activity != null) publication?.prefer(activity)
        onPauseOrDispose { publication?.close() }
    }
    val view = LocalView.current
    DisposableEffect(uri != null) {
        view.keepScreenOn = uri != null
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
internal fun RequestRoute(
    graph: Graph,
    stack: MutableList<Route>,
    orderId: String,
) {
    val model = viewModel { RequestViewModel(orderId, graph.board, graph.time, graph::nfc) }
    val page by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PollWhileShown(graph)
    val content = page as? RequestPage.Content
    OfferCode(
        content
            ?.request
            ?.offeredCode
            ?.uri,
    )
    if (content == null) {
        ScreenFrame(stringResource(R.string.request_title), onBack = { stack.pop() }) {
            if (page == RequestPage.Loading) {
                LoadingState(stringResource(R.string.loading))
            } else {
                ErrorState(stringResource(R.string.details_failed), stringResource(R.string.details_failed_message))
            }
        }
        return
    }
    RequestScreen(
        content.request,
        RequestActions(
            onBack = { stack.pop() },
            onDetails = { stack.push(Route.Details(orderId)) },
            onNewRequest = { stack.resetTo(Route.NewRequest) },
            onOpenNfcSettings = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
            onCheckAgain = {
                graph.board.recheck()
                graph.poller.checkNow()
            },
            onShowCodeAnyway = model::showCodeAnyway,
        ),
    )
}

@Composable
internal fun HistoryRoute(
    graph: Graph,
    stack: MutableList<Route>,
) {
    val model = viewModel { HistoryViewModel(graph.board, graph.time) }
    val state by model.state.collectAsStateWithLifecycle()
    PollWhileShown(graph)
    HistoryScreen(
        state,
        HistoryActions(
            onBack = { stack.pop() },
            onOpen = { stack.push(Route.Details(it)) },
            onRetry = model::retry,
            onNewRequest = { stack.resetTo(Route.NewRequest) },
        ),
    )
}

@Composable
internal fun DetailsRoute(
    graph: Graph,
    stack: MutableList<Route>,
    orderId: String,
) {
    val model =
        viewModel {
            DetailsViewModel(orderId, createSavedStateHandle(), graph.board, graph.refunds, graph.time, graph.scope)
        }
    val page by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PollWhileShown(graph)
    OrderDetailsScreen(
        when (val current = page) {
            DetailsPage.Loading -> OrderDetailsState.Loading
            DetailsPage.Failed -> OrderDetailsState.Failed
            is DetailsPage.Content -> OrderDetailsState.Content(current.order)
        },
        OrderDetailsActions(
            onBack = { stack.pop() },
            onShareReceipt = context::share,
            onStartRefund = model::startRefund,
            refund =
                RefundActions(model::amount, model::address, { model.sign() }, model::closeRefund) {
                    model.sign(beyondConfirmed = true)
                },
            onCopy = context::copy,
            onDismissRefund = model::dismiss,
            onReportRefundSent = model::reportSent,
        ),
    )
}

private fun Context.copy(value: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, value))
}

private fun Context.share(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}
