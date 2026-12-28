package io.github.antik21.arrivals.sample.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.antik21.arrivals.sample.Graph
import io.github.antik21.arrivals.sample.screen.NewRequestViewModel
import io.github.antik21.arrivals.sample.screen.SetupViewModel
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestActions
import io.github.antik21.arrivals.sample.ui.newrequest.NewRequestScreen
import io.github.antik21.arrivals.sample.ui.setup.SetupActions
import io.github.antik21.arrivals.sample.ui.setup.SetupScreen

@Composable
internal fun SetupRoute(
    graph: Graph,
    stack: MutableList<Route>,
) {
    val model = viewModel { SetupViewModel(createSavedStateHandle(), graph.settings, graph.wallet, graph.nodes) }
    val state by model.state.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) {
        if (done) {
            model.left()
            stack.resetTo(Route.NewRequest)
        }
    }
    BackHandler(enabled = state.pendingAddress != null, onBack = model::cancel)
    SetupScreen(
        state,
        SetupActions(
            onConnectWallet = model::connect,
            onAddressChange = model::type,
            onUseAddress = model::useTyped,
            onAccept = model::accept,
            onCancel = model::cancel,
        ),
        onBack =
            when {
                state.pendingAddress != null -> model::cancel
                stack.size > 1 -> ({ stack.pop() })
                else -> null
            },
    )
}

@Composable
internal fun NewRequestRoute(
    graph: Graph,
    stack: MutableList<Route>,
) {
    val model =
        viewModel {
            NewRequestViewModel(
                createSavedStateHandle(),
                graph.board,
                graph.settings,
                graph.endpoint.token,
                graph.nodes,
                graph.time,
            )
        }
    val state by model.state.collectAsStateWithLifecycle()
    val created by model.created.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    LifecycleStartEffect(model) {
        // A rotation is not leaving.
        onStopOrDispose { if (activity?.isChangingConfigurations != true) model.screenLeft() }
    }
    LaunchedEffect(created) {
        created?.let {
            model.left()
            stack.push(Route.Request(it))
        }
    }
    NewRequestScreen(
        state,
        NewRequestActions(
            onAmountChange = model::amount,
            onNoteChange = model::note,
            onCreate = model::create,
            onHistory = { stack.push(Route.History) },
            onAbout = { stack.push(Route.About) },
            onChangeAddress = { stack.push(Route.Setup) },
        ),
    )
}
