package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.format.decimalText
import io.github.antik21.arrivals.sample.logic.AmountInput
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.ClockOff
import io.github.antik21.arrivals.sample.logic.NOTE_LENGTH
import io.github.antik21.arrivals.sample.logic.NodeChecks
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.objections
import io.github.antik21.arrivals.sample.logic.readAmount
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.NewRequestUi
import io.github.antik21.arrivals.sample.model.RequestBlockUi
import io.github.antik21.arrivals.sample.present.formatAmount
import io.github.antik21.arrivals.sample.present.formatTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration

private const val AMOUNT = "amount"
private const val NOTE = "note"

// Longer than a double tap takes.
private const val ARM_MILLIS = 1_000L
private val SAME_DIFFERENCE = Duration.ofMinutes(1)

class NewRequestViewModel(
    private val saved: SavedStateHandle,
    private val board: Board,
    private val settings: Settings,
    private val token: Token,
    private val nodes: NodeChecks,
    private val time: TimeSource,
) : ViewModel() {
    private val current = MutableStateFlow(form(saved[AMOUNT] ?: "", saved[NOTE] ?: ""))
    val state: StateFlow<NewRequestUi> = current

    private val opened = MutableStateFlow<String?>(null)

    // The checks of the last tap; null once the order is being saved, which leaving must not cut.
    private var asking: Job? = null

    /** The id of the order just saved, until [left]. */
    val created: StateFlow<String?> = opened

    fun amount(text: String) {
        if (tooLate()) return
        val plain = decimalText(text)
        saved[AMOUNT] = plain
        current.update {
            form(plain, it.note).copy(blocked = it.blocked as? RequestBlockUi.ClockOff, revision = it.revision)
        }
    }

    fun note(text: String) {
        if (tooLate() || text.length > NOTE_LENGTH) return
        val note = text
        saved[NOTE] = note
        current.update { it.copy(note = note) }
    }

    // A key that beat the lock of the fields: they are built again to show what is being requested.
    private fun tooLate(): Boolean {
        val creating = current.value.creating
        if (creating) current.update { it.copy(revision = it.revision + 1) }
        return creating
    }

    fun create() {
        val form = current.value
        val recipient = settings.receivingAddress
        val input = readAmount(form.amount, token.decimals)
        val warned = form.blocked as? RequestBlockUi.ClockOff
        if (form.creating || warned?.ready == false || recipient == null || input !is AmountInput.Valid) return
        current.update { it.copy(creating = true, saveFailed = false) }
        val check =
            viewModelScope.launch(start = CoroutineStart.LAZY) {
                val objections = nodes.objections(recipient, time)
                if (settings.receivingAddress != recipient) {
                    current.update { it.copy(creating = false) }
                    return@launch
                }
                val address = objections.address?.toUi()
                if (address != null) {
                    current.update { it.copy(creating = false, blocked = RequestBlockUi.BadAddress(address)) }
                    return@launch
                }
                val clock = objections.clock
                if (clock != null && !warned.confirms(clock)) {
                    warn(clock)
                    return@launch
                }
                current.update { it.copy(blocked = null) }
                asking = null
                val order =
                    try {
                        board
                            .create(recipient, token, input.amount.toDecimalString(), form.note.trim().ifEmpty { null })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Without a stored order there is no code.
                        current.update { it.copy(creating = false, saveFailed = true) }
                        return@launch
                    }
                saved[AMOUNT] = ""
                saved[NOTE] = ""
                // The fields own what is typed: they are told that the app emptied them.
                current.update { form("", "").copy(revision = it.revision + 1) }
                opened.value = order.id
            }
        asking = check
        check.start()
    }

    /** A warning, a refusal and a check still under way belong to this visit only. */
    fun screenLeft() {
        val dropped = asking
        asking = null
        dropped?.cancel()
        current.update { it.copy(blocked = null, creating = it.creating && dropped == null) }
    }

    // Never a dead end: the network's clock can drift too, so the next tap goes ahead.
    private suspend fun warn(clock: ClockOff) {
        val warning =
            RequestBlockUi.ClockOff(formatTime(clock.phone), formatTime(clock.network), clock.difference())
        current.update { it.copy(creating = false, blocked = warning) }
        delay(ARM_MILLIS)
        current.update { if (it.blocked == warning) it.copy(blocked = warning.copy(ready = true)) else it }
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

private fun ClockOff.difference() = Duration.between(phone, network)

private fun RequestBlockUi.ClockOff?.confirms(clock: ClockOff): Boolean =
    this != null && (clock.difference() - difference).abs() <= SAME_DIFFERENCE
