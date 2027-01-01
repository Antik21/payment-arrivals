package io.github.antik21.arrivals.sample.model

import androidx.compose.runtime.Immutable

/** How checking the chain is going. The data layer decides when one failure becomes [Failed]. */
enum class CheckUi {
    /** A request just created here: nobody has seen its code yet. */
    First,
    Current,

    /** A reopened order, or one checked long ago, before its first answer: no code yet and nothing to report. */
    Rechecking,

    /** The last check failed; what is shown is still the last known state. */
    Retrying,

    /** Checks keep failing, or a reopened order cannot be checked. */
    Failed,
}

/**
 * [amount] is the order total. [code] is null when there is none. [secondsLeft] is null once expiry
 * no longer matters. [codeRevealed] is the receiver's choice to show a code for an unchecked order.
 */
@Immutable
data class RequestUi(
    val amount: AmountUi,
    val note: String?,
    val code: PaymentCodeUi?,
    val status: OrderStatusUi,
    val secondsLeft: Long?,
    val nfc: NfcUi,
    val issueCount: Int = 0,
    val label: String? = null,
    val check: CheckUi = CheckUi.Current,
    val codeRevealed: Boolean = false,
    /** Amounts of transfers that were seen and then disappeared from the network. */
    val vanished: List<String> = emptyList(),
    val noticeUnsaved: Boolean = false,
) {
    /** A payment once seen is not taken back by a failing check; anything else becomes unknown. */
    val shownStatus: OrderStatusUi
        get() = if (check == CheckUi.Failed && status !is OrderStatusUi.Paid) OrderStatusUi.Unknown else status

    val isFirstCheck: Boolean get() = check == CheckUi.First && status == OrderStatusUi.Unknown

    val isRechecking: Boolean get() = check == CheckUi.Rechecking && status == OrderStatusUi.Unknown

    /** The order may already be paid and the receiver has to find out before asking for money. */
    val needsCheck: Boolean get() = shownStatus == OrderStatusUi.Unknown && !isFirstCheck && !isRechecking

    private val asksForPayment: Boolean
        get() = isFirstCheck || shownStatus.awaitsMoney() || (needsCheck && codeRevealed)

    /** The one condition for both the visible code and NFC, so that they cannot differ. */
    val offeredCode: PaymentCodeUi? get() = code.takeIf { asksForPayment }

    /** What the code asks for when that is not the total: then it is the figure the screen is about. */
    val stillDue: AmountUi?
        get() =
            code?.asks?.takeIf {
                it != amount && (shownStatus is OrderStatusUi.PartiallyPaid || offeredCode != null)
            }

    val codeMissing: Boolean get() = code == null && asksForPayment

    /** The next state after a check. A revealed code is hidden again as soon as the status changes. */
    fun checked(
        status: OrderStatusUi,
        check: CheckUi,
    ): RequestUi {
        val next = copy(status = status, check = check)
        return next.copy(codeRevealed = codeRevealed && next.shownStatus == shownStatus)
    }
}
