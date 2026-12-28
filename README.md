# payment-arrivals

A Kotlin library for Android apps that receive [Solana Pay](https://docs.solanapay.com) payments and must know
what really arrived.

**Status: unreleased.** Nothing is published to Maven. The group `io.github.antik21.arrivals` is reserved in the code only:
there are no coordinates you can depend on yet. Versions before 1.0 will not keep binary compatibility.

## The problem

Showing a payment request is easy. Knowing what came back is not. A payer can send too little, too much, twice,
late, or another token. A wallet adds its own instructions. A node can lag, rate limit or keep a short history.
"I did not see the payment" then looks like "it was not paid", and the payer is asked to pay again.

The library reads the chain, computes what arrived from token balance changes, says what is wrong with it,
and builds a refund transaction for your wallet to sign. When it cannot be sure, it says `Unknown`.

## What it does

- Builds and parses Solana Pay transfer request URIs. Amounts are exact integers, never floating point.
- Finds transfers by the order's reference and by the receiving token account.
- Computes what arrived from balance changes of the recipient's own associated token account.
- Reconciles orders with transfers: `AwaitingPayment`, `Expired`, `PartiallyPaid`, `Paid` (confirmed or
  finalized), `Unknown`; issues `Overpaid`, `DuplicatePayment`, `LatePayment`, `WrongAsset`, `Ambiguous`;
  stray transfers that no order can claim.
- Builds an unsigned refund of a finalized transfer, tells what became of a sent one, and searches for a refund
  that a wallet sent itself.
- Tells what is behind an address before money is sent there (`addressKind`), and reads the chain's clock
  (`clusterTime`), which block times and therefore lateness are measured by.
- Offers the request URI over NFC as a read-only tag (`:nfc`).

## What it does not do

- It never holds keys or funds and signs nothing.
- It has no backend and no analytics. It talks to the RPC node you configure.
- It does not store anything itself. You implement `ScanStore` and save your orders and refunds.
  `checkScanStore` tests your store.
- It does not send payments, convert currencies or print fiscal receipts.
- Orders accept one token of the classic Token program. Token-2022 is rejected. SOL sent under an order's
  reference is reported as `WrongAsset`, never as paid.

## Modules

| Module | Type | Contents |
|---|---|---|
| `:core` | Kotlin/JVM | request URIs, amounts, addresses, RPC client, detection, reconciliation, refunds |
| `:nfc` | Android library | Type 4 NDEF tag emulation that serves a `solana:` URI; does not depend on `:core` |
| `:sample` | Android app, Compose | reference receiver app, devnet and test tokens only |

## Requirements

- JDK 21 to build. `:core` and `:nfc` are compiled for Java 17.
- Android SDK with platforms 37 and 37.1. Gradle configures all modules, so set `ANDROID_HOME` also for `:core` tasks.
- `:nfc` and `:sample`: Android 8.0 (API 26) or newer. The sample targets API 36.
- `:core` brings OkHttp and kotlinx.coroutines into your API. It also uses kotlinx.serialization and
  `web3-solana` inside.
- Exact versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

## Build, run, verify

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk
```

| Command | What it does | Run on 2026-12-28 |
|---|---|---|
| `./gradlew :core:build` | compile, unit tests, Android Lint, ktlint, file length | passed |
| `./gradlew :core:localNetworkTest -Psurfpool=/path/to/surfpool` | payment and refund scenarios on an offline [Surfpool](https://docs.surfpool.run) node | passed, Surfpool 1.12.0 |
| `./gradlew build` | everything, debug and release | passed |
| `./gradlew :sample:installDebug` | installs the sample on a connected device or emulator | passed on an API 36 emulator with `adb install` |

To use the sample: enter or connect a receiving address, create a request, and pay it from a wallet set to devnet
with Circle's devnet USDC. The request is offered as a QR code and over NFC. A refund needs a Mobile Wallet Adapter
wallet on the same device, with devnet SOL for the fee. No real wallet has been tried yet.
To run against a local node instead, see [docs/architecture.md](docs/architecture.md#running-against-a-local-node).

## Usage

This is [`UsageExample.kt`](core/src/test/kotlin/io/github/antik21/arrivals/UsageExample.kt) from the tests.
It compiles with the build, and `ReadmeExampleTest` fails when this block and that file differ.
You supply storage, the screen, the wallet and an `RpcClient`, for example `RpcClient(Cluster.DEVNET)`.
Further nodes of the same cluster go into `fallbacks`, for example
`RpcClient(Cluster.DEVNET, fallbacks = listOf(OkHttpRpcTransport(secondUrl)))`; the next one is asked when a node
fails ([ADR 0025](docs/adr/0025-fallback-nodes.md)). `checkNodes()` tells which of them cannot be used.

```kotlin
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
```

Notes on the example:

- Pass every order that can still change to `scan`, and every order to `reconcile`. A transfer of an omitted order
  looks stray. Add the ids of orders you did not scan to `incompleteOrderIds`.
- RPC trouble does not make `scan` throw. It is in `ScanReport.failures`. Errors of your store are thrown.
- `Paid(Confirmed)` can still disappear with a fork. Wait for `Finalized` if the loss matters. A refund is only
  built for a finalized transfer.
- `RefundBuilder` throws `RefundException` for a refused transfer, amount or destination, and `RpcException`
  when the node cannot be relied on.
- Record every refund before the wallet opens, and never allow two open refunds of one transfer.
  The sample shows one way: [ADR 0014](docs/adr/0014-sample-storage-and-refund-recovery.md).
- Run the public devnet node gently: it is heavily rate limited.
- The library names no other node. Before you configure one, fallbacks included, read its provider's terms: some do
  not allow an app to pass the service on to its users.

### NFC

```text
val publication = PaymentTag.publish(uri)   // the tag now serves this request
publication.prefer(activity)                // while the activity is resumed
publication.close()                         // when the request leaves the screen
```

A compiled screen is in
[`nfc/src/test/.../UsageExample.kt`](nfc/src/test/kotlin/io/github/antik21/arrivals/nfc/UsageExample.kt).
`PaymentTag.state(context)` says whether the device can emulate a tag now.

## Known limits

**Finding nothing is not proof.**

- A node with a short or damaged history can answer with less than happened. The library cannot tell that from a
  complete history, so a payment it has never seen may stay unseen.
- `RefundSearch.NothingSeen` does not mean a refund was not sent.
- `TransactionOutcome.DidNotLand` can be proven only for about a minute after the blockhash expires. Later the
  answer is `Undetermined` and a person checks the wallet. A node stuck as a whole may answer `StillPossible`
  for as long as it is stuck.
- The sample app asks about a refund only while it is on screen (ADR 0027): left right after signing, it may no longer
  be able to prove that the refund was not sent, and the person settles it.
- The reasoning assumes an Agave-like RPC node with the usual status cache, not a service with its own index.

**Nodes.**

- A node can answer falsely within the protocol: the library checks which cluster it says it serves, not what it says
  about transactions. Use nodes you trust, over https.
- A node whose history begins after an order was made and after the last complete read cannot complete it: payments
  it lists count, otherwise the order stays `Unknown` and the failure says where the history begins. The same happens with a
  node that lacks `getFirstAvailableBlock` or `getBlockTime`.
- That check trusts one address to be one history. Public addresses are often balancers over several backends:
  if they keep different amounts, or a ledger has holes, a payment can still be hidden. So can a device clock more than an hour fast when the order is made.
- Surfpool names the slot it started at as its first block, so on it an order made within an hour of the start stays
  `Unknown` until paid. `solana-test-validator` names slot 0.
- With several nodes, if none answers `getSignatureStatuses`, long reads cannot finish and orders stay `Unknown`.
- A node that answers slowly, but within the call timeout, makes a scan long: only silent ones are bounded.
- An `RpcTransport` of your own has to limit time and size itself.
- One scan reads at most 500 transactions of histories, shared between them, so a long backlog takes several scans.
  A new payment on the same address is seen once the backlog behind it is read.
- Every scan loads all stored transfers; remove those of orders you no longer check.
- A `ScanStore` that fails, for example on a full disk, makes `scan` throw; payments are read again next time.

**Payments and refunds.**

- A transfer without the order's reference is never attached to an order automatically.
- A history that grows faster than the node lets it be read never completes; its order stays `Unknown`.
- A transaction version newer than 1 leaves the order `Unknown`. The first read of a token account walks its
  whole history.
- The payer is known only in the simple case. With an exchange, a program or a sponsored fee, ask for an address.
- A wallet that is a program address, such as a multisig, cannot be a refund destination.

**Wallets that send themselves.** Some wallets sign and send on their own, may replace the blockhash and may
return no signature. Then `transactionOutcome` cannot be used. `RefundFinder` searches by memo: a match proves
that the money moved, no match proves nothing. The recorded block height may not bound when such a transaction
can still land.

**NFC.**

- Only Android phones with host card emulation (HCE) can offer the tag.
- The payer's wallet must open `solana:` from a tag (`NDEF_DISCOVERED`). An iPhone does not.
- The tag can be read while the screen is on and the device unlocked, also when your app is in the background,
  until you close the publication.
- Another app that emulates an NDEF tag may cause a system chooser.

**Not tested on real devices.**

- No real reader and no real wallet has opened the NFC request.
- No real wallet has signed a refund through Mobile Wallet Adapter.
- Scanning the sample's QR code with a real camera is not recorded as checked.
- What was checked and what was not is in the [test report](docs/test-report.md).

**Local network tests** cannot show everything a public cluster does, for example the stage between `confirmed`
and `finalized`. See [ADR 0012](docs/adr/0012-local-network-tests.md).

**Sample app.** It does not show transfers without a reference, cannot delete single orders, and slows down with
hundreds of orders.

## Safety

- The library and the sample never handle private keys. Signing happens in your wallet.
- An unsure state is `Unknown`. Do not show it as unpaid and do not ask the payer to pay again.
- A refund destination is never guessed. Show the full address before signing.
- Each `Cluster` has a genesis hash, and scanning and refunds refuse a node that serves another cluster.
- The sample works on devnet only. The library takes the cluster as a parameter, but this project is not tested
  on mainnet and claims no security audit.
- The refund memo is public on chain and contains the order id. Put no personal data in order ids or memos.

## Documents

[Architecture](docs/architecture.md) · [Decisions](docs/adr/) · [Test plan](docs/test-plan.md) ·
[Sample privacy policy](docs/privacy-policy.md) · [Store listing draft](docs/store/listing.md)

## Licence

Apache License 2.0. See [LICENSE](LICENSE).
