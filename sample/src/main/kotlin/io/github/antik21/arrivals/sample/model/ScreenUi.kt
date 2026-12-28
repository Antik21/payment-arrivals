package io.github.antik21.arrivals.sample.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.antik21.arrivals.sample.R
import java.time.Duration

enum class AddressError(
    @param:StringRes val message: Int,
) {
    Invalid(R.string.error_address_invalid),
    TokenAccount(R.string.error_address_token_account),
    Mint(R.string.error_address_mint),
    Program(R.string.error_address_program),
    NotWallet(R.string.error_address_not_wallet),
    Unchecked(R.string.error_address_unchecked),
}

enum class AmountError(
    @param:StringRes val message: Int,
) {
    NotANumber(R.string.error_amount_not_number),
    Separators(R.string.error_amount_separators),
    Ambiguous(R.string.error_amount_ambiguous),
    Zero(R.string.error_amount_zero),
    TooManyDecimals(R.string.error_amount_decimals),
    TooLarge(R.string.error_amount_large),
}

enum class WalletError(
    @param:StringRes val message: Int,
) {
    NoWallet(R.string.error_wallet_missing),
    Refused(R.string.error_wallet_refused),
    Timeout(R.string.error_wallet_timeout),
    Failed(R.string.error_wallet_failed),
    NotAWallet(R.string.error_wallet_not_a_wallet),
}

@Immutable
data class SetupUi(
    val typedAddress: String = "",
    val addressError: AddressError? = null,
    val savedAddress: String? = null,
    val connecting: Boolean = false,
    /** The node is being asked what the typed address is. */
    val checking: Boolean = false,
    val walletError: WalletError? = null,
    /** Received but not stored: nothing changes until the person accepts it. */
    val pendingAddress: String? = null,
)

@Immutable
data class NewRequestUi(
    val tokenSymbol: String,
    val amount: String = "",
    val note: String = "",
    val amountError: AmountError? = null,
    val creating: Boolean = false,
    /** The exact amount the button will request; null while the text is not an amount. */
    val asks: AmountUi? = null,
    val saveFailed: Boolean = false,
    /** Why the last tap created nothing. */
    val blocked: RequestBlockUi? = null,
    /** Grows when the app sets the texts itself. */
    val revision: Int = 0,
)

@Immutable
sealed interface RequestBlockUi {
    /** The phone's clock and the network's disagree. */
    data class ClockOff(
        val phone: String,
        val network: String,
        /** The network minus the phone: what a confirmation was given for. */
        val difference: Duration,
        /** False for a moment, so that the second half of a double tap does not confirm it. */
        val ready: Boolean = false,
    ) : RequestBlockUi

    /** The saved receiving address is not a wallet. */
    data class BadAddress(
        val why: AddressError,
    ) : RequestBlockUi
}

enum class NfcUi { Ready, Off, Unsupported }

@Immutable
data class OrderRowUi(
    val orderId: String,
    val amount: AmountUi,
    val note: String?,
    val label: String?,
    val day: String,
    val time: String,
    val status: OrderStatusUi,
    val issueCount: Int = 0,
    val check: CheckUi = CheckUi.Current,
)

@Immutable
sealed interface HistoryUi {
    data object Loading : HistoryUi

    data object Failed : HistoryUi

    data class Content(
        val orders: List<OrderRowUi>,
    ) : HistoryUi
}
