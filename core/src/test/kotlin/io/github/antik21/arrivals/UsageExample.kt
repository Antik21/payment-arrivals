package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundFinder
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.refund.refundMemo
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration
import java.time.Instant

private val POLL_PAUSE = Duration.ofSeconds(4)

/** Step 1: create the order, store it, and only then show its URI as a QR code or NFC tag. */
internal suspend fun createRequest(
    merchantWallet: String,
    save: suspend (PaymentOrder) -> Unit,
): Pair<PaymentOrder, String> {
    val order =
        OrderFactory().create(
            id = "coffee-42",
            recipient = Address(merchantWallet),
            token = Token.DEVNET_USDC,
            amount = "4.50",
            validFor = Duration.ofMinutes(10),
            label = "Corner cafe",
        )
    save(order)
    return order to order.toTransferRequest().toUri()
}

/**
 * Step 2: scan and reconcile until finalized transfers cover the order. Cancel the coroutine to stop.
 * Keep one [Scanner] per store, and run this on a background dispatcher.
 */
internal suspend fun watchForPayment(
    scanner: Scanner,
    order: PaymentOrder,
    show: (OrderResult) -> Unit,
    pause: suspend (Duration) -> Unit,
): OrderResult {
    while (true) {
        // A real application passes every stored order here and to the reconciler, paid ones too.
        val report = scanner.scan(listOf(order))
        val result =
            Reconciler.reconcile(
                orders = listOf(order),
                transfers = report.transfers,
                now = SystemTimeSource.now(),
                incompleteOrderIds = report.incompleteOrders,
            )
        val outcome = result.orders.getValue(order.id)
        show(outcome)
        // An expired order is scanned on: a late payment still counts.
        if (outcome.status == OrderStatus.Paid(Confirmation.Finalized)) return outcome
        val retryAfter =
            report.failures
                .filterIsInstance<RpcException.RateLimited>()
                .firstNotNullOfOrNull { it.retryAfter }
        pause(maxOf(retryAfter ?: Duration.ZERO, POLL_PAUSE))
    }
}

/** What to tell the person at the till. Show `outcome.issues` too. */
internal fun describe(status: OrderStatus): String =
    when (status) {
        OrderStatus.AwaitingPayment -> {
            "No payment seen yet"
        }

        OrderStatus.Expired -> {
            "Expired, no payment seen"
        }

        is OrderStatus.PartiallyPaid -> {
            "Missing ${status.missing.toDecimalString()}"
        }

        is OrderStatus.Paid -> {
            if (status.confirmation == Confirmation.Finalized) "Paid" else "Paid, not final yet"
        }

        // The history was not read completely. This is not "unpaid".
        OrderStatus.Unknown -> {
            "Could not check. Do not ask to pay again."
        }
    }

/** Step 3: an unsigned refund of what is left of [transfer], or null when the payer must give an address. */
internal suspend fun buildRefund(
    rpc: RpcClient,
    order: PaymentOrder,
    transfer: ObservedTransfer,
    refundedBefore: TokenAmount,
    addressFromPayer: Address? = null,
): RefundTransaction? =
    try {
        RefundBuilder(rpc).build(
            order = order,
            transfer = transfer,
            amount = TokenAmount(transfer.amount.baseUnits - refundedBefore.baseUnits, transfer.amount.decimals),
            alreadyRefunded = refundedBefore,
            destinationOwner = addressFromPayer,
        )
    } catch (_: RefundException.AddressRequired) {
        null
    }

/** Step 4: [sign] is the merchant's wallet, signing without sending; [remember] stores what a retry needs. */
internal suspend fun sendRefund(
    rpc: RpcClient,
    refund: RefundTransaction,
    sign: suspend (ByteArray) -> ByteArray,
    remember: suspend (signature: String, signed: ByteArray, lastValidBlockHeight: Long) -> Unit,
): String {
    val signed = sign(refund.transaction)
    // Stored before sending: if the answer is lost, the signature is still known.
    remember(transactionSignature(signed), signed, refund.lastValidBlockHeight)
    // On an exception do not build again: send the same bytes again, or ask for the outcome.
    return rpc.sendTransaction(signed)
}

/** Ask this before building a second refund of a transfer. */
internal suspend fun refundMayBeRebuilt(
    rpc: RpcClient,
    previous: RefundTransaction,
    signature: String,
): Boolean =
    when (rpc.transactionOutcome(signature, previous.lastValidBlockHeight)) {
        TransactionOutcome.Failed, TransactionOutcome.DidNotLand -> true

        // Undetermined goes to a person, who checks the sending wallet's history.
        TransactionOutcome.StillPossible, TransactionOutcome.Landed, TransactionOutcome.Undetermined -> false
    }

/**
 * For a wallet that sent the refund itself and returned no signature.
 * [RefundSearch.NothingSeen] does not mean "not sent": never send again because of it.
 */
internal suspend fun findSentRefund(
    rpc: RpcClient,
    order: PaymentOrder,
    transfer: ObservedTransfer,
    destination: Address,
    amount: TokenAmount,
    earlierRefunds: Set<String>,
): RefundSearch =
    RefundFinder(rpc).find(
        SentRefundQuery(
            sender = order.recipient,
            token = order.token,
            destination = destination,
            amount = amount,
            memo = refundMemo(order, transfer.signature),
            notBefore = transfer.blockTime ?: Instant.EPOCH,
            exclude = earlierRefunds,
        ),
    )
