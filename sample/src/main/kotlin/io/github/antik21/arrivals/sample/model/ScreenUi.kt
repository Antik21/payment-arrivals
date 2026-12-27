package io.github.antik21.arrivals.sample.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.antik21.arrivals.sample.R

enum class AddressError(
    @param:StringRes val message: Int,
) {
    Invalid(R.string.error_address_invalid),
}

enum class AmountError(
    @param:StringRes val message: Int,
) {
    NotANumber(R.string.error_amount_not_number),
    Zero(R.string.error_amount_zero),
    TooManyDecimals(R.string.error_amount_decimals),
    TooLarge(R.string.error_amount_large),
}

enum class WalletError(
    @param:StringRes val message: Int,
) {
    NoWallet(R.string.error_wallet_missing),
    Failed(R.string.error_wallet_failed),
}

@Immutable
data class SetupUi(
    val typedAddress: String = "",
    val addressError: AddressError? = null,
    val savedAddress: String? = null,
    val connecting: Boolean = false,
    val walletError: WalletError? = null,
)

@Immutable
data class NewRequestUi(
    val tokenSymbol: String,
    val amount: String = "",
    val note: String = "",
    val amountError: AmountError? = null,
    val creating: Boolean = false,
)

enum class NfcUi { Ready, Off, Unsupported }

@Immutable
data class OrderRowUi(
    val orderId: String,
    val amount: AmountUi,
    val note: String?,
    val created: String,
    val status: OrderStatusUi,
    val issueCount: Int = 0,
)

@Immutable
sealed interface HistoryUi {
    data object Loading : HistoryUi

    data object Failed : HistoryUi

    data class Content(
        val orders: List<OrderRowUi>,
    ) : HistoryUi
}
