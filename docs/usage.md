# Usage

The whole path: request, scan, reconcile, close, refund. What to store is in [storage](storage.md).

This is [`UsageExample.kt`](../core/src/test/kotlin/io/github/antik21/arrivals/UsageExample.kt) from the tests.
It compiles with the build, and `ReadmeExampleTest` fails when this block and that file differ.
You supply storage, the screen, the wallet and an `RpcClient`, for example `RpcClient(Cluster.DEVNET)`.
Further nodes of the same cluster go into `fallbacks`, for example
`RpcClient(Cluster.DEVNET, fallbacks = listOf(OkHttpRpcTransport(secondUrl)))`; the next one is asked when a node
fails ([ADR 0025](adr/0025-fallback-nodes.md)). `checkNodes()` tells which of them cannot be used.

```kotlin
package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.ClosedPayment
import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.reconcile.ReconciliationResult
import io.github.antik21.arrivals.reconcile.StrayTransfer
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundFinder
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.request.toRemainderRequest
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

private val POLL_PAUSE = Duration.ofSeconds(4)
private const val MAX_DOUBLINGS = 4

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
 * Keep one [Scanner] per store.
 */
internal suspend fun watchForPayment(
    scanner: Scanner,
    order: PaymentOrder,
    show: (OrderResult) -> Unit,
    recordVanished: suspend (List<ObservedTransfer>) -> Unit,
    askPerson: suspend (List<StrayTransfer>, List<ClosedPayment>) -> Unit,
    saveForRefunds: suspend (List<ObservedTransfer>) -> Unit,
    pause: suspend (Duration) -> Unit,
): OrderResult {
    var failedScans = 0
    while (true) {
        // A real application passes every order it has not closed, here and to the reconciler, paid ones too.
        val report = scanner.scan(listOf(order))
        val result = Reconciler.reconcile(listOf(order), report, Instant.now())
        takeNote(scanner, report, recordVanished)
        // Money no order was credited with. Both repeat in every result while the store holds it.
        if (result.strayTransfers.isNotEmpty() || result.closedPayments.isNotEmpty()) {
            askPerson(result.strayTransfers, result.closedPayments)
        }
        val outcome = result.orders.getValue(order.id)
        show(outcome)
        // An expired order is scanned on: a late payment still counts.
        if (outcome.status == OrderStatus.Paid(Confirmation.Finalized)) {
            // With issues, a person settles them first, and the order is closed after that.
            if (outcome.issues.isNotEmpty()) return outcome
            // Closing deletes them from the scan store.
            saveForRefunds(outcome.transfers)
            // Refused: the order stays open, and the next scan decides again.
            if (closeOrder(scanner, order, result)) return outcome
        }
        // The library does not repeat requests: the next scan does, after a pause that grows while they fail.
        failedScans = if (report.failures.isEmpty()) 0 else minOf(failedScans + 1, MAX_DOUBLINGS)
        val backoff = POLL_PAUSE.multipliedBy(1L shl failedScans)
        // Randomised, so that many devices do not come back to a node at the same moment.
        val jittered = backoff.plusMillis(Random.nextLong(backoff.toMillis() / 2))
        val retryAfter =
            report.failures
                .filterIsInstance<RpcException.RateLimited>()
                .firstNotNullOfOrNull { it.retryAfter }
        pause(maxOf(retryAfter ?: Duration.ZERO, jittered))
    }
}

/** For an order paid in part: a request for the rest, under the same reference. */
internal fun requestForTheRest(
    order: PaymentOrder,
    status: OrderStatus.PartiallyPaid,
): String = order.toRemainderRequest(status).toUri()

/**
 * Payments that were seen and then vanished from the chain are repeated until acknowledged, so that none is missed.
 * [record] stores what follows from them first.
 */
internal suspend fun takeNote(
    scanner: Scanner,
    report: ScanReport,
    record: suspend (List<ObservedTransfer>) -> Unit,
) {
    if (report.disappeared.isEmpty()) return
    record(report.disappeared)
    scanner.acknowledge(report.disappeared)
}

/**
 * When nothing about an order is left to settle. [seen] is the result this was decided on. False means the order
 * stays open: reconcile again later. Save first what a refund may need (docs/storage.md).
 */
internal suspend fun closeOrder(
    scanner: Scanner,
    order: PaymentOrder,
    seen: ReconciliationResult,
): Boolean = order in scanner.close(listOf(order), seen).closed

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

/**
 * Step 3: an unsigned refund of what is left of [transfer], or null when nothing is left.
 * [RefundException.AddressRequired] means: ask the payer for a wallet and pass it as [addressFromPayer].
 */
internal suspend fun buildRefund(
    rpc: RpcClient,
    order: PaymentOrder,
    transfer: ObservedTransfer,
    refundedBefore: TokenAmount,
    addressFromPayer: Address? = null,
): RefundTransaction? {
    if (refundedBefore >= transfer.amount) return null
    return RefundBuilder(rpc).build(
        order = order,
        transfer = transfer,
        amount = transfer.amount - refundedBefore,
        alreadyRefunded = AlreadyRefunded(refundedBefore),
        destinationOwner = addressFromPayer,
    )
}

/** Step 4: [sign] is the merchant's wallet, signing without sending; [remember] stores what a retry needs. */
internal suspend fun sendRefund(
    rpc: RpcClient,
    refund: RefundTransaction,
    sign: suspend (ByteArray) -> ByteArray,
    remember: suspend (signature: Signature, signed: ByteArray, lastValidBlockHeight: Long) -> Unit,
): Signature {
    val signed = sign(refund.transaction)
    // Stored before sending: if the answer is lost, the signature is still known.
    remember(transactionSignature(signed), signed, refund.lastValidBlockHeight)
    // On an exception do not build again: send the same bytes again, or ask for the outcome.
    return rpc.sendTransaction(signed)
}

/** Ask this before building a second refund of a transfer. */
internal suspend fun refundMayBeRebuilt(
    rpc: RpcClient,
    signature: Signature,
    lastValidBlockHeight: Long,
): Boolean =
    when (rpc.transactionOutcome(signature, lastValidBlockHeight)) {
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
    earlierRefunds: Set<Signature>,
): RefundSearch = RefundFinder(rpc).find(SentRefundQuery.of(order, transfer, destination, amount, earlierRefunds))
```

## Notes

- Pass the same orders to `scan` and to `reconcile`: every order you have not closed, paid and expired ones too.
  A transfer of an order left out looks stray. An order the scan did not read completely, or was not given, is
  `Unknown` unless already covered.
- `Scanner.close` is for an order with nothing left to settle. It takes the result that was decided on, deletes what
  is stored about the order and never lets its payment go to another one. It refuses an order with a transfer that is
  not final, or that the result does not show. What arrives for a closed order later is in `closedPayments`: it is not
  necessarily a second payment ([ADR 0031](adr/0031-closing-orders.md)).
- `ScanReport.disappeared` repeats until `Scanner.acknowledge` ([ADR 0032](adr/0032-vanished-payments.md)).
- A store belongs to one cluster. With another one, `scan` and `stored()` throw `StoreClusterException`:
  see [docs/storage.md](storage.md#storeclusterexception).
- Before the first scan, `scanner.stored()` shows what is paid from storage alone.
- The suspending calls are main-safe. To choose their dispatcher, pass it to `RpcClient`.
- RPC trouble does not make `scan` throw. It is in `ScanReport.failures`. Errors of your store are thrown.
- `Paid(Confirmed)` can still disappear with a fork. Wait for `Finalized` if the loss matters. A refund is only
  built for a finalized transfer.
- `RefundBuilder` throws `RefundException` for a refused transfer, amount or destination, and `RpcException`
  when the node cannot be relied on.
- Record every refund before the wallet opens, and never allow two open refunds of one transfer.
  The sample shows one way: [ADR 0014](adr/0014-sample-storage-and-refund-recovery.md).
- Run the public devnet node gently: it is heavily rate limited.
- The library names no other node. Before you configure one, fallbacks included, read its provider's terms: some do
  not allow an app to pass the service on to its users.

## NFC

```text
val publication = PaymentTag.publish(uri)   // the tag now serves this request
publication.prefer(activity)                // while the activity is resumed
publication.close()                         // when the request leaves the screen
```

A compiled screen is in
[`nfc/src/test/.../UsageExample.kt`](../nfc/src/test/kotlin/io/github/antik21/arrivals/nfc/UsageExample.kt).
`PaymentTag.state(context)` says whether the device can emulate a tag now.
