package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.Ledger
import io.github.antik21.arrivals.sample.logic.orElse
import io.github.antik21.arrivals.sample.model.HistoryUi
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.RequestUi
import io.github.antik21.arrivals.sample.present.requestUi
import io.github.antik21.arrivals.sample.present.rowUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant

private const val TICK_MILLIS = 1_000L

/** The time, once a second while somebody watches: expiry changes statuses without any news from the chain. */
internal fun ticks(time: Clock): Flow<Instant> =
    flow {
        while (true) {
            emit(time.instant())
            delay(TICK_MILLIS)
        }
    }

sealed interface RequestPage {
    data object Loading : RequestPage

    /** No such order, or storage could not be read: there is nothing to offer. */
    data object Missing : RequestPage

    data class Content(
        val request: RequestUi,
    ) : RequestPage
}

class RequestViewModel(
    private val orderId: String,
    private val board: Board,
    private val time: Clock,
    private val nfc: () -> NfcUi,
) : ViewModel() {
    // The status the receiver asked to see a code for; any change of status hides the code again.
    private val revealedFor = MutableStateFlow<OrderStatusUi?>(null)

    /** Computed as it is collected, unlike the first value of [state], which can be minutes old. */
    val pages: Flow<RequestPage> =
        combine(board.state, ticks(time), revealedFor) { board, now, revealed -> page(board, now, revealed) }

    val state: StateFlow<RequestPage> =
        pages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), RequestPage.Loading)

    init {
        viewModelScope.launch { board.load() }
    }

    fun retry() {
        viewModelScope.launch { board.load() }
    }

    /** The page as it is this instant. */
    fun current(): RequestPage = page(board.state.value, time.instant(), revealedFor.value)

    fun showCodeAnyway() {
        val shown = (state.value as? RequestPage.Content)?.request ?: return
        revealedFor.value = shown.shownStatus
    }

    private fun page(
        state: BoardState,
        now: Instant,
        revealed: OrderStatusUi?,
    ): RequestPage = orElse(RequestPage.Missing) { build(state, now, revealed) }

    private fun build(
        state: BoardState,
        now: Instant,
        revealed: OrderStatusUi?,
    ): RequestPage {
        val ledger =
            when (state) {
                BoardState.Loading -> return RequestPage.Loading
                BoardState.Failed, BoardState.OtherCluster -> return RequestPage.Missing
                is BoardState.Ready -> state.ledger
            }
        val view =
            ledger.views(now, board.uptime.elapsed()).firstOrNull { it.order.id == orderId }
                ?: return RequestPage.Missing
        val request = view.requestUi(now, nfc())
        if (revealed != null && revealed != request.shownStatus) revealedFor.value = null
        return RequestPage.Content(request.copy(codeRevealed = revealed == request.shownStatus))
    }
}

class HistoryViewModel(
    private val board: Board,
    time: Clock,
) : ViewModel() {
    val state: StateFlow<HistoryUi> =
        combine(board.state, ticks(time)) { state, now ->
            orElse(HistoryUi.Failed) {
                when (state) {
                    BoardState.Loading -> HistoryUi.Loading
                    BoardState.Failed, BoardState.OtherCluster -> HistoryUi.Failed
                    is BoardState.Ready -> state.ledger.history(now)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), HistoryUi.Loading)

    init {
        retry()
    }

    fun retry() {
        viewModelScope.launch { board.load() }
    }

    private fun Ledger.history(now: Instant) = HistoryUi.Content(views(now, board.uptime.elapsed()).map { it.rowUi() })
}
