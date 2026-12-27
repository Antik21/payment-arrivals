package io.github.antik21.arrivals.sample.model

/** Stable names for automation. Changing one breaks the scripts that drive the app. */
object TestTags {
    const val DEVNET_BANNER = "devnet-banner"
    const val BACK = "back"
    const val LOADING = "state-loading"
    const val EMPTY = "state-empty"
    const val ERROR = "state-error"
    const val RETRY = "retry"

    const val SETUP_SCREEN = "screen-setup"
    const val CONNECT_WALLET = "connect-wallet"
    const val ADDRESS_INPUT = "address-input"
    const val USE_ADDRESS = "use-address"
    const val SAVED_ADDRESS = "saved-address"
    const val WALLET_ERROR = "wallet-error"

    const val NEW_REQUEST_SCREEN = "screen-new-request"
    const val AMOUNT_INPUT = "amount-input"
    const val NOTE_INPUT = "note-input"
    const val CREATE = "create-request"
    const val OPEN_HISTORY = "open-history"
    const val OPEN_ABOUT = "open-about"
    const val CHANGE_ADDRESS = "change-address"

    const val REQUEST_SCREEN = "screen-request"
    const val AMOUNT = "amount"
    const val ORDER_TOTAL = "order-total"
    const val CODE_AMOUNT = "code-amount"
    const val AUTO_UPDATE = "auto-update"
    const val CHECK_FAILED = "check-failed"
    const val CHECKING = "status-checking"
    const val CHECK_AGAIN = "check-again"
    const val SHOW_CODE = "show-code"
    const val MAY_BE_PAID = "may-be-paid"
    const val QR = "qr"
    const val NFC_HINT = "nfc-hint"
    const val NFC_SETTINGS = "nfc-settings"
    const val TIME_LEFT = "time-left"
    const val NEW_REQUEST = "new-request"
    const val OPEN_DETAILS = "open-details"

    const val HISTORY_SCREEN = "screen-history"

    const val DETAILS_SCREEN = "screen-details"
    const val SHARE_RECEIPT = "share-receipt"
    const val COPY_RECIPIENT = "copy-recipient"
    const val COPY_REFERENCE = "copy-reference"
    const val COPY_PAYER = "copy-payer"
    const val COPY_TRANSACTION = "copy-transaction"
    const val NO_TRANSFERS = "no-transfers"
    const val START_REFUND = "start-refund"
    const val REFUND_FORM = "refund-form"
    const val REFUND_AMOUNT = "refund-amount"
    const val REFUND_RECIPIENT = "refund-recipient"
    const val REFUND_CHECK = "refund-check"
    const val REFUND_SIGN = "refund-sign"
    const val REFUND_CLOSE = "refund-close"
    const val REFUND_SENT = "refund-sent"
    const val REFUND_FAILED = "refund-failed"

    const val ABOUT_SCREEN = "screen-about"

    fun order(orderId: String): String = "order-$orderId"

    fun status(status: OrderStatusUi): String =
        when (status) {
            OrderStatusUi.AwaitingPayment -> "status-awaiting"
            OrderStatusUi.Expired -> "status-expired"
            is OrderStatusUi.PartiallyPaid -> "status-partial"
            is OrderStatusUi.Paid -> if (status.finalized) "status-paid" else "status-confirmed"
            OrderStatusUi.Unknown -> "status-unknown"
        }
}
