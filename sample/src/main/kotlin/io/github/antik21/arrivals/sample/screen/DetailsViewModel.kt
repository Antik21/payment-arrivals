package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.format.decimalText
import io.github.antik21.arrivals.sample.logic.AmountInput
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.BoardState
import io.github.antik21.arrivals.sample.logic.DismissAnswer
import io.github.antik21.arrivals.sample.logic.OrderView
import io.github.antik21.arrivals.sample.logic.RefundAttempt
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.ReportAnswer
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.answerOrNull
import io.github.antik21.arrivals.sample.logic.excess
import io.github.antik21.arrivals.sample.logic.history
import io.github.antik21.arrivals.sample.logic.isBeyond
import io.github.antik21.arrivals.sample.logic.open
import io.github.antik21.arrivals.sample.logic.orElse
import io.github.antik21.arrivals.sample.logic.readAmount
import io.github.antik21.arrivals.sample.logic.settled
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.AmountError
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DismissUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.RefundProblem
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.present.amountUi
import io.github.antik21.arrivals.sample.present.detailsUi
import io.github.antik21.arrivals.sample.present.excessSources
import io.github.antik21.arrivals.sample.present.formatAmount
import io.github.antik21.arrivals.sample.present.refundable
import io.github.antik21.arrivals.sample.present.suggestedRefund
import io.github.antik21.arrivals.sample.present.takesPayment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

sealed interface DetailsPage {
    data object Loading : DetailsPage

    data object Failed : DetailsPage

    data class Content(
        val order: OrderDetailsUi,
    ) : DetailsPage
}

/** [refunds] outlives the screen: leaving it must not cancel a refund half way. */
class DetailsViewModel(
    private val orderId: String,
    private val saved: SavedStateHandle,
    private val board: Board,
    private val flow: RefundFlow,
    private val time: TimeSource,
    private val refunds: CoroutineScope,
) : ViewModel() {
    private val form = MutableStateFlow(saved.refundForm())
    private val answers = MutableStateFlow(emptyMap<String, DismissUi>())

    private val closed = MutableStateFlow(false)
    private var opened = 0

    private val cards = combine(answers, flow.notes, ::Cards)

    val state: StateFlow<DetailsPage> =
        combine(board.state, ticks(time), form, cards, closed, ::page)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), DetailsPage.Loading)

    init {
        viewModelScope.launch { board.load() }
        // A form open while a refund of its transfer appeared or settled is dropped, never offered again.
        viewModelScope.launch {
            board.state.collect { board ->
                val ledger = (board as? BoardState.Ready)?.ledger ?: return@collect
                if (form.value?.isStale(ledger.refunds, orderId) == true) closeOutdated()
            }
        }
    }

    fun retry() {
        viewModelScope.launch { board.load() }
    }

    fun startRefund(signature: String) {
        val (view, records) = current() ?: return
        val transfer = view.result.transfers.firstOrNull { it.signature == signature } ?: return
        val key = TransferKey(transfer.signature, transfer.recipient)
        val finalized = transfer.confirmation == Confirmation.Finalized
        if (!finalized || !view.refundable(transfer) || records.open(key) != null) return
        val suggested = view.suggestedRefund(transfer, records)
        closed.value = false
        change(
            RefundForm(
                transfer = key,
                history = records.history(orderId),
                amount = if (suggested.baseUnits == 0uL) "" else formatAmount(suggested),
                prefill = suggested.baseUnits.takeIf { it != 0uL },
                revision = ++opened,
            ),
        )
    }

    fun amount(text: String) = type { it.copy(amount = decimalText(text), prefill = null) }

    fun address(text: String) = type { it.copy(address = text, refusalShown = false, addressMissing = false) }

    fun closeRefund() {
        if (form.value?.step != RefundStepUi.InWallet) change(null)
        closed.value = false
    }

    private fun closeOutdated() {
        change(null)
        closed.value = true
    }

    fun sign(beyondConfirmed: Boolean = false) {
        val open = form.value?.takeIf { it.editable } ?: return
        val (view, records) = current() ?: return
        if (open.isStale(records, orderId)) return closeOutdated()
        val transfer = view.transfer(open) ?: return
        val amount = view.amount(open) as? AmountInput.Valid ?: return
        if (amount.amount.baseUnits > view.left(transfer, records)) return
        if (!beyondConfirmed && view.excess(records).isBeyond(amount.amount.baseUnits)) return
        // The person was already told that the history could not be checked and signs again.
        val unchecked = (open.step as? RefundStepUi.Problem)?.problem == RefundProblem.Unchecked
        val destination =
            if (view.knownPayer(transfer, open) != null) {
                null
            } else {
                runCatching { Address(open.address) }.getOrNull() ?: return change(open.copy(addressMissing = true))
            }
        change(open.copy(step = RefundStepUi.InWallet))
        refunds.launch {
            val attempt =
                answerOrNull { flow.send(view.order, transfer, amount.amount, destination, open.history, unchecked) }
            finished(attempt)
        }
    }

    private fun finished(attempt: RefundAttempt?) {
        if (attempt == RefundAttempt.Outdated) return closeOutdated()
        val open = form.value ?: return
        val records = current()?.second ?: emptyList()
        // What this attempt itself recorded is not a change behind the person's back.
        val mine = records.filter { it.orderId == orderId }
        val before =
            open.history
                .split(',')
                .map { it.substringBefore(':') }
                .toSet()
        val made = mine.firstOrNull { it.transfer == open.transfer && it.id !in before }
        val now = open.copy(history = records.history(orderId), attempt = made?.id)
        change(
            when (attempt) {
                null -> {
                    now.copy(step = RefundStepUi.Problem(RefundProblem.StorageFailed, canRetry = false))
                }

                is RefundAttempt.AddressRequired -> {
                    now.copy(
                        address = "",
                        refusal = attempt.reason,
                        refusalShown = true,
                        step = RefundStepUi.Editing,
                        revision = ++opened,
                    )
                }

                else -> {
                    now.copy(step = attempt.step())
                }
            },
        )
    }

    fun dismiss(refundId: String) {
        refunds.launch {
            val answer =
                when (answerOrNull { flow.dismiss(refundId) }) {
                    DismissAnswer.Closed, DismissAnswer.Landed, DismissAnswer.Pending, DismissAnswer.Incomplete -> null
                    DismissAnswer.StillPossible -> DismissUi.StillPossible
                    DismissAnswer.Unreachable -> DismissUi.Unreachable
                    null -> DismissUi.StorageFailed
                }
            answered(refundId, answer)
        }
    }

    private fun answered(
        refundId: String,
        answer: DismissUi?,
    ) = answers.update { if (answer == null) it - refundId else it + (refundId to answer) }

    fun reportSent(refundId: String) {
        refunds.launch {
            val answer =
                when (answerOrNull { flow.reportSent(refundId) }) {
                    ReportAnswer.NotOnChain -> DismissUi.NotOnChain
                    ReportAnswer.Unreachable -> DismissUi.Unreachable
                    null -> DismissUi.StorageFailed
                    ReportAnswer.Taken, ReportAnswer.Pending, ReportAnswer.Incomplete -> null
                }
            answered(refundId, answer)
        }
    }

    // Once a signature was asked for, the form only reports: typing must not bring the button back.
    private fun type(edit: (RefundForm) -> RefundForm) {
        val open = form.value ?: return
        // A key that beat the field's lock is not taken: the field is built again to show what is being signed.
        if (!open.editable) return change(open.copy(revision = ++opened))
        change(edit(open).copy(step = RefundStepUi.Editing))
    }

    private fun change(next: RefundForm?) {
        form.value = next
        saved.keep(next)
    }

    private fun current(): Pair<OrderView, List<RefundRecord>>? =
        orElse(null) {
            val ledger = (board.state.value as? BoardState.Ready)?.ledger
            val view = ledger?.views(time.now(), board.uptime.elapsed())?.firstOrNull { it.order.id == orderId }
            view?.let { it to ledger.refunds }
        }

    private fun page(
        state: BoardState,
        now: Instant,
        open: RefundForm?,
        cards: Cards,
        closed: Boolean,
    ): DetailsPage = orElse(DetailsPage.Failed) { build(state, now, open, cards, closed) }

    private fun build(
        state: BoardState,
        now: Instant,
        open: RefundForm?,
        cards: Cards,
        closed: Boolean,
    ): DetailsPage {
        val ledger =
            when (state) {
                BoardState.Loading -> return DetailsPage.Loading
                BoardState.Failed -> return DetailsPage.Failed
                is BoardState.Ready -> state.ledger
            }
        val view =
            ledger.views(now, board.uptime.elapsed()).firstOrNull { it.order.id == orderId }
                ?: return DetailsPage.Failed
        val refund =
            open?.takeUnless { it.isStale(ledger.refunds, orderId) }?.let {
                view.refundUi(it.followed(ledger.refunds), ledger.refunds)
            }
        return DetailsPage
            .Content(
                view
                    .detailsUi(ledger.refunds, cards.answers, cards.notes)
                    .copy(refund = refund, formClosed = closed, canShowCode = view.takesPayment(now)),
            )
    }

    private fun OrderView.transfer(open: RefundForm): ObservedTransfer? =
        result.transfers.firstOrNull {
            it.signature == open.transfer.signature && it.recipient == open.transfer.recipient
        }

    private fun OrderView.knownPayer(
        transfer: ObservedTransfer,
        open: RefundForm,
    ): Address? =
        transfer.payer?.takeIf {
            open.refusal == null && order.reference in transfer.accountKeys && it != order.recipient
        }

    private fun OrderView.left(
        transfer: ObservedTransfer,
        records: List<RefundRecord>,
    ): ULong {
        val settled = records.settled(TransferKey(transfer.signature, transfer.recipient))
        return if (settled < transfer.amount.baseUnits) transfer.amount.baseUnits - settled else 0uL
    }

    // An untouched prefill is taken as it is: "1.125" typed by hand is ambiguous, the app's own figure is not.
    private fun OrderView.amount(open: RefundForm): AmountInput =
        open.prefill?.let { AmountInput.Valid(TokenAmount(it, order.token.decimals)) }
            ?: readAmount(open.amount, order.token.decimals)

    private fun OrderView.refundUi(
        open: RefundForm,
        records: List<RefundRecord>,
    ): RefundUi? {
        val transfer = transfer(open) ?: return null
        val input = amount(open)
        val tooMuch = input is AmountInput.Valid && input.amount.baseUnits > left(transfer, records)
        val error =
            when {
                !open.editable -> null
                tooMuch -> AmountError.TooLarge
                input is AmountInput.Invalid -> input.problem.toUi()
                input == AmountInput.Incomplete && open.amount.isNotBlank() -> AmountError.NotANumber
                else -> null
            }
        val payer = knownPayer(transfer, open)
        val pending = records.open(open.transfer)
        val address = pending?.destination?.base58 ?: payer?.base58
        val recipient =
            if (address != null) {
                RefundRecipientUi.Known(address)
            } else {
                RefundRecipientUi.Ask(open.address, addressError(open), open.refusal.takeIf { open.refusalShown })
            }
        val excess = excess(records)
        val units = (input as? AmountInput.Valid)?.amount?.baseUnits
        val beyond =
            units?.takeIf { open.editable && error == null && excess.isBeyond(it) }?.let {
                when {
                    it <= excess.due -> {
                        BeyondUi.NotFinal
                    }

                    excess.returned == 0uL -> {
                        BeyondUi.MoreThanExcess
                    }

                    else -> {
                        val returned = TokenAmount(excess.returned, order.token.decimals)
                        BeyondUi.Returned(order.amountUi(returned).text)
                    }
                }
            }
        val sources = excessSources()
        val from = sources.takeIf { open.editable && excess.due > 0u && transfer.signature !in it }.orEmpty()
        return RefundUi(
            open.transfer.signature,
            open.amount,
            order.token.symbol,
            recipient,
            error,
            open.step,
            beyond,
            from,
            order.amountUi(TokenAmount(left(transfer, records), order.token.decimals)).text,
            open.revision,
        )
    }

    private fun addressError(open: RefundForm): AddressError? {
        val text = open.address
        return when {
            text.isBlank() && !open.addressMissing -> null
            runCatching { Address(text) }.isSuccess -> null
            else -> AddressError.Invalid
        }
    }
}

/** What the cards of open refunds show beyond the records. */
private data class Cards(
    val answers: Map<String, DismissUi>,
    val notes: Map<String, Set<RefundNote>>,
)
