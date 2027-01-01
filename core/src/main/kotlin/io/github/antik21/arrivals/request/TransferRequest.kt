package io.github.antik21.arrivals.request

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.reconcile.OrderStatus
import java.net.URLDecoder

/**
 * A Solana Pay v1 transfer request, `solana:<recipient>?...`.
 *
 * [amount] is in user units and stays text because the URI does not carry the mint's decimals.
 * A null [splToken] means SOL. Throws [IllegalArgumentException] for an amount that is not a plain decimal.
 */
public class TransferRequest(
    public val recipient: Address,
    public val amount: String? = null,
    public val splToken: Address? = null,
    references: List<Address> = emptyList(),
    public val label: String? = null,
    public val message: String? = null,
    public val memo: String? = null,
) {
    public val references: List<Address> = references.toList()

    init {
        require(amount == null || TokenAmount.DECIMAL_TEXT.matches(amount)) {
            "Malformed amount: ${amount?.length} characters"
        }
    }

    override fun equals(other: Any?): Boolean =
        other is TransferRequest &&
            recipient == other.recipient &&
            amount == other.amount &&
            splToken == other.splToken &&
            references == other.references &&
            label == other.label &&
            message == other.message &&
            memo == other.memo

    override fun hashCode(): Int = listOf(recipient, amount, splToken, references, label, message, memo).hashCode()

    // Without the texts, as in PaymentOrder.
    override fun toString(): String =
        "TransferRequest(recipient=$recipient, amount=$amount, splToken=$splToken, references=$references)"

    /** The URI for a QR code or NFC tag. Text is percent-encoded UTF-8, so a space is `%20` and never `+`. */
    public fun toUri(): String {
        val query =
            buildList {
                amount?.let { add("amount=$it") }
                splToken?.let { add("spl-token=$it") }
                references.forEach { add("reference=$it") }
                label?.let { add("label=${encode(it)}") }
                message?.let { add("message=${encode(it)}") }
                memo?.let { add("memo=${encode(it)}") }
            }
        return SCHEME + recipient + if (query.isEmpty()) "" else query.joinToString("&", prefix = "?")
    }

    public companion object {
        private const val SCHEME = "solana:"
        private const val UNRESERVED = "-_.!~*'()"

        /**
         * Reads a URI; `+` and `%20` both mean a space. Unknown parameters are ignored.
         *
         * @throws IllegalArgumentException for another scheme, a transaction request link, a bad address,
         * amount or percent escape, or a repeated parameter other than `reference`.
         */
        public fun parse(uri: String): TransferRequest {
            require(uri.startsWith(SCHEME, ignoreCase = true)) { "Not a solana: URI" }
            val body = uri.substring(SCHEME.length)
            val references = mutableListOf<Address>()
            val fields = mutableMapOf<String, String>()
            body.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.forEach { pair ->
                val name = decode(pair.substringBefore('='))
                val value = decode(pair.substringAfter('=', ""))
                if (name == "reference") {
                    references += Address(value)
                } else {
                    require(fields.put(name, value) == null) { "A parameter is repeated" }
                }
            }
            return TransferRequest(
                recipient = Address(body.substringBefore('?')),
                amount = fields["amount"],
                splToken = fields["spl-token"]?.let(::Address),
                references = references,
                label = fields["label"],
                message = fields["message"],
                memo = fields["memo"],
            )
        }

        private fun decode(text: String): String = URLDecoder.decode(text, "UTF-8")

        private fun encode(text: String): String =
            buildString {
                text.encodeToByteArray().forEach { byte ->
                    val char = byte.toInt().toChar()
                    if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in UNRESERVED) {
                        append(char)
                    } else {
                        append("%%%02X".format(byte.toInt() and 0xFF))
                    }
                }
            }
    }
}

/** The request that pays this order in full, with its single reference. */
public fun PaymentOrder.toTransferRequest(): TransferRequest = request(amount)

/**
 * The request for what is missing of an order paid in part, under the same reference.
 *
 * @throws IllegalArgumentException when [status] is not of an order of this amount.
 */
public fun PaymentOrder.toRemainderRequest(status: OrderStatus.PartiallyPaid): TransferRequest {
    val received = status.received
    require(received.decimals == token.decimals && received < amount && status.missing == amount - received) {
        "Not a partial payment of this order"
    }
    return request(status.missing)
}

private fun PaymentOrder.request(amount: TokenAmount): TransferRequest =
    TransferRequest(
        recipient = recipient,
        amount = amount.toDecimalString(),
        splToken = token.mint,
        references = listOf(reference),
        label = label,
        message = message,
        memo = memo,
    )
