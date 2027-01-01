package io.github.antik21.arrivals.sample.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.antik21.arrivals.sample.BuildConfig
import io.github.antik21.arrivals.sample.Graph
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.answerOrNull
import io.github.antik21.arrivals.sample.ui.about.AboutScreen
import io.github.antik21.arrivals.sample.ui.about.OtherClusterScreen

@Composable
fun ArrivalsNavHost(graph: Graph) {
    val start = remember { if (graph.settings.receivingAddress == null) Route.Setup else Route.NewRequest }
    val stack = rememberBackStack(start)

    val board by graph.board.state.collectAsStateWithLifecycle()
    LaunchedEffect(graph) { graph.board.load() }
    // Nothing of the app makes sense over another network's payments, so this is all it shows.
    if (board == BoardState.OtherCluster) {
        OtherClusterScreen()
        return
    }

    LifecycleStartEffect(graph) {
        val watching = graph.refundWatch.acquire()
        onStopOrDispose { watching.close() }
    }

    NavDisplay(
        backStack = stack,
        onBack = { stack.pop() },
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
    ) { route ->
        NavEntry(route) {
            when (route) {
                Route.Setup -> SetupRoute(graph, stack)
                Route.NewRequest -> NewRequestRoute(graph, stack)
                is Route.Request -> RequestRoute(graph, stack, route.orderId)
                Route.History -> HistoryRoute(graph, stack)
                is Route.Details -> DetailsRoute(graph, stack, route.orderId)
                Route.About -> AboutRoute(graph, stack)
            }
        }
    }
}

@Composable
private fun AboutRoute(
    graph: Graph,
    stack: MutableList<Route>,
) {
    val foreign by produceState(emptyList<String>()) { value = answerOrNull { graph.foreignNodes() }.orEmpty() }
    AboutScreen(BuildConfig.VERSION_NAME, { stack.pop() }, foreignNodes = foreign)
}
