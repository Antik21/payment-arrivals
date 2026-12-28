package io.github.antik21.arrivals.sample.navigation

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import io.github.antik21.arrivals.sample.designsystem.LoadingState
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame
import io.github.antik21.arrivals.sample.screen.DetailsPage
import io.github.antik21.arrivals.sample.screen.DetailsViewModel
import io.github.antik21.arrivals.sample.screen.HistoryViewModel
import io.github.antik21.arrivals.sample.screen.RequestPage
import io.github.antik21.arrivals.sample.screen.RequestViewModel
import io.github.antik21.arrivals.sample.ui.details.LoadFailed
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import io.github.antik21.arrivals.sample.ui.history.HistoryActions
import io.github.antik21.arrivals.sample.ui.history.HistoryScreen
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import kotlinx.coroutines.launch

@Composable
private fun PollWhileShown(
    graph: Graph,
    /** The screen is the one a payer pays from. */
    awaiting: Boolean = false,
) {
    LifecycleStartEffect(graph) {
        val watching = graph.poller.acquire(awaiting)
        onStopOrDispose { watching.close() }
    }
}

/** The tag and the lit screen follow the code on screen: nothing else decides them. */
@Composable
internal fun OfferCode(
    offered: () -> String?,
    publish: (String, Activity?) -> AutoCloseable? = ::publishTag,
) {
    val activity: Activity? = LocalActivity.current
    val uri = offered()
    LifecycleResumeEffect(uri) {
        // Read again: on the way back this runs before the recomposition that would change the key.
        val publication = offered()?.let { publish(it, activity) }
        onPauseOrDispose { publication?.close() }
    }
    val view = LocalView.current
    DisposableEffect(uri != null) {
        view.keepScreenOn = uri != null
        activity?.keepOutOfRecents(uri != null)
        onDispose {
            view.keepScreenOn = false
            activity?.keepOutOfRecents(false)
        }
    }
}

// Android shows its last picture of the app in Recents and for a moment on the way back: a code long out of date.
private fun Activity.keepOutOfRecents(hidden: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!hidden)
}

private fun publishTag(
    uri: String,
    activity: Activity?,
): AutoCloseable? {
    val publication = runCatching { PaymentTag.publish(uri) }.getOrNull()
    if (activity != null) publication?.prefer(activity)
    return publication
}

/** The request page as the screen holds it. What it held on leaving may have gone stale since. */
@Composable
internal fun shownPage(model: RequestViewModel): State<RequestPage> {
    val shown = remember(model) { mutableStateOf(model.current()) }
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(model) {
        // Set at once: the code is published on resume, before anything is collected or recomposed.
        shown.value = model.current()
        val watching = scope.launch { model.pages.collect { shown.value = it } }
        onStopOrDispose { watching.cancel() }
    }
    return shown
}

@Composable
internal fun RequestRoute(
    graph: Graph,
    stack: MutableList<Route>,
    orderId: String,
) {
    val model = viewModel { RequestViewModel(orderId, graph.board, graph.time, graph::nfc) }
    val shown = shownPage(model)
    val page by shown
    val context = LocalContext.current
    PollWhileShown(graph, awaiting = true)
    val content = page as? RequestPage.Content
    OfferCode({
        (shown.value as? RequestPage.Content)
            ?.request
            ?.offeredCode
            ?.uri
    })
    if (content == null) {
        ScreenFrame(stringResource(R.string.request_title), onBack = { stack.pop() }) {
            if (page == RequestPage.Loading) {
                LoadingState(stringResource(R.string.loading))
            } else {
                LoadFailed(model::retry)
            }
        }
        return
    }
    RequestScreen(
        content.request,
        RequestActions(
            onBack = { stack.pop() },
            onDetails = { stack.open(Route.Details(orderId)) },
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
            onRetry = model::retry,
            onShowCode = { stack.open(Route.Request(orderId)) },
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
