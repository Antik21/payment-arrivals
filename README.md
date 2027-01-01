<p align="center"><img src="docs/store/assets/icon.svg" width="96" alt=""></p>
<h1 align="center">payment-arrivals</h1>
<p align="center">Kotlin library for Android apps that receive <a href="https://docs.solanapay.com">Solana Pay</a> payments:<br>
request, detect, reconcile, refund.</p>
<p align="center">
<img src="https://img.shields.io/badge/licence-Apache--2.0-00687A" alt="Licence: Apache-2.0">
<img src="https://img.shields.io/badge/Kotlin-2.1%2B-00687A" alt="Kotlin 2.1 or newer">
<img src="https://img.shields.io/badge/Android-8.0%2B-00687A" alt="Android 8.0 or newer">
<img src="https://img.shields.io/badge/status-0.1.0%2C_unreleased-8A5100" alt="Status: 0.1.0, unreleased">
</p>

**Status: unreleased.** Tested on an emulator, a local Solana network and the JVM. Not tested on phones, with real
wallets or on mainnet. No security audit.

## What it does

A payer can send too little, too much, twice, late or in another token, and an RPC node can lag, limit requests or keep
a short history. The library reads token balance changes from the chain and gives each order a status:

| Status | Meaning |
|---|---|
| `AwaitingPayment` | the history was read completely, nothing arrived |
| `PartiallyPaid` | with the missing amount |
| `Paid` | `Confirmed` or `Finalized` |
| `Expired` | the time is over, nothing arrived |
| `Unknown` | the history could not be read completely; **not** the same as unpaid |

Issues come with the status: `Overpaid`, `DuplicatePayment`, `LatePayment`, `WrongAsset`, `Ambiguous`.

- Solana Pay transfer request URIs, as text for a QR code or as an NFC tag.
- Exact integer amounts, no floating point.
- Unsigned refund transactions, protection against a second refund, and the outcome of a sent one.
- Fallback RPC nodes, limits on time and size, a check of the genesis hash.
- No keys, no custody, no backend, no analytics.

<p align="center">
<img src="docs/images/waiting.png" width="23%" alt="Sample app: waiting for payment">
<img src="docs/images/partly-paid.png" width="23%" alt="Sample app: partly paid">
<img src="docs/images/overpaid.png" width="23%" alt="Sample app: overpaid order">
<img src="docs/images/refunded.png" width="23%" alt="Sample app: refunded">
</p>
<p align="center"><sub>The sample app on an emulator, test tokens only.</sub></p>

## How it works

```mermaid
flowchart LR
    Order[PaymentOrder] -->|toTransferRequest| Uri["solana: URI<br>QR or NFC"]
    Uri --> Wallet[Payer's wallet]
    Wallet -->|transfer with reference| Chain[(Solana)]
    Chain -->|RpcClient| Scanner
    Scanner <--> Store[("ScanStore<br>yours")]
    Scanner -->|ScanReport| Reconciler
    Order --> Reconciler
    Reconciler --> Result["OrderResult<br>status and issues"]
    Result -->|finalized transfer| Refund[RefundBuilder]
    Refund -->|unsigned transaction| Merchant[Your wallet signs]
```

1. Each order has its own `reference`, an address that the payer's wallet adds to the transfer.
2. `Scanner` reads the histories of the reference and of the receiving token account.
3. The amount is the balance change of the recipient's token account, whatever instructions the wallet used.
4. `Reconciler` is a pure function: orders, scan report and time in, results out.

## Modules

| Module | Type | Contents |
|---|---|---|
| `:core` | Kotlin/JVM | URIs, amounts, RPC client, scanning, reconciliation, refunds |
| `:nfc` | Android library | NDEF Type 4 tag emulation (HCE) for a `solana:` URI; does not depend on `:core` |
| `:testing` | Kotlin/JVM | `checkScanStore` and builders for your tests |
| `:sample` | Android app, Compose | reference receiver, devnet only |

## Install

Not published yet: these coordinates do not resolve from a public repository.
To try the library, [build it from source](docs/building.md#use-it-from-a-checkout).

```kts
dependencies {
    implementation("io.github.antik21:payment-arrivals-core:0.1.0")
    implementation("io.github.antik21:payment-arrivals-nfc:0.1.0") // optional
    testImplementation("io.github.antik21:payment-arrivals-testing:0.1.0")
}
```

| | `core` | `nfc` |
|---|---|---|
| `minSdk` | 26 | 26 |
| `compileSdk` | 37 | 31 |
| Java | 17 | 17 |
| Kotlin | 2.1.0 on the JVM, 2.2.10 on Android | 2.2.10 |

No R8 rules are needed.

## Quick start

```kotlin
package io.github.antik21.arrivals

import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration
import java.time.Instant

internal fun newOrder(wallet: Address): PaymentOrder =
    OrderFactory().create(
        id = "coffee-42",
        recipient = wallet,
        token = Token.DEVNET_USDC,
        amount = "4.50",
        validFor = Duration.ofMinutes(10),
    )

/** Save the order first, then show this as a QR code or an NFC tag. */
internal fun paymentUri(order: PaymentOrder): String = order.toTransferRequest().toUri()

/** Keep one per store. */
internal fun newScanner(store: ScanStore): Scanner = Scanner(RpcClient(Cluster.DEVNET), store)

/** Call it again after a pause, until the order is paid and finalized. */
internal suspend fun check(
    scanner: Scanner,
    openOrders: List<PaymentOrder>,
): Map<String, OrderResult> {
    val report = scanner.scan(openOrders)
    return Reconciler.reconcile(openOrders, report, Instant.now()).orders
}
```

`ScanStore` is a map of strings that you implement over your database: [storage](docs/storage.md).
Closing orders, vanished payments, retry pauses and refunds are in the [usage guide](docs/usage.md).

## Rules for a safe integration

- Never show `Unknown` as unpaid, and never ask to pay again because of it.
- Pass every order that you have not closed to `scan` and `reconcile`, paid ones too.
- Wait for `Finalized` when a loss matters. `Confirmed` can still disappear with a fork.
- Record a refund before the wallet opens. Allow one open refund per transfer.
- Put no personal data in order ids: the refund memo is public.

## Limits

- Classic Token program only. Token-2022 is rejected, SOL is reported as `WrongAsset`.
- A transfer without the order's reference is never attached to an order automatically.
- A node that hides part of its history can hide a payment. Use nodes you trust.

All of them: [known limits](docs/limits.md).

## Documentation

| | |
|---|---|
| [Usage](docs/usage.md) | the whole path with refunds, and NFC |
| [Storage](docs/storage.md) | what to save and how to implement `ScanStore` |
| [Architecture](docs/architecture.md) | modules, data flow, running against a local node |
| [Decisions](docs/adr/) | why it works this way |
| [Building](docs/building.md) | requirements and commands |
| [Test report](docs/test-report.md) | what was checked and what was not |
| [Changelog](CHANGELOG.md) | versions and compatibility |

## Licence

[Apache License 2.0](LICENSE)
