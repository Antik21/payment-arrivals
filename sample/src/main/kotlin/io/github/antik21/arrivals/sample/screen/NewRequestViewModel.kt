package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.logic.AmountInput
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.readAmount
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.present.formatAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val AMOUNT = "amount"
private const val NOTE = "note"
private const val NOTE_LENGTH = 140

class NewRequestViewModel(
    private val saved: SavedStateHandle,
    private val board: Board,
    private val settings: Settings,
    private val token: Token,
) : ViewModel() {
    private val current = MutableStateFlow(form(saved[AMOUNT] ?: "", saved[NOTE] ?: ""))
    val state: StateFlow<NewRequestUi> = current

    private val opened = MutableStateFlow<String?>(null)

    /** The id of the order just saved, until [left]. */
    val created: StateFlow<String?> = opened

    fun amount(text: String) {
        saved[AMOUNT] = text
        current.update { form(text, it.note) }
    }

    fun note(text: String) {
        val note = text.take(NOTE_LENGTH)
        saved[NOTE] = note
        current.update { it.copy(note = note) }
    }

    fun create() {
        val form = current.value
        val recipient = settings.receivingAddress
        val input = readAmount(form.amount, token.decimals)
        if (form.creating || recipient == null || input !is AmountInput.Valid) return
        current.update { it.copy(creating = true, saveFailed = false) }
        viewModelScope.launch {
            val order =
                try {
                    board.create(recipient, token, input.amount.toDecimalString(), form.note.trim().ifEmpty { null })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Without a stored order there is no code.
                    current.update { it.copy(creating = false, saveFailed = true) }
                    return@launch
                }
            saved[AMOUNT] = ""
            saved[NOTE] = ""
            current.value = form("", "")
            opened.value = order.id
        }
    }

    fun left() {
        opened.value = null
    }

    private fun form(
        amount: String,
        note: String,
    ): NewRequestUi {
        val input = readAmount(amount, token.decimals)
        return NewRequestUi(
            tokenSymbol = token.symbol,
            amount = amount,
            note = note,
            amountError = (input as? AmountInput.Invalid)?.problem?.toUi(),
            asks = (input as? AmountInput.Valid)?.let { AmountUi(formatAmount(it.amount), token.symbol) },
        )
    }
}
