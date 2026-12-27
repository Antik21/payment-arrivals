# Architecture

An open-source Kotlin toolkit for Android apps that **receive** Solana Pay payments.
It builds the request, finds what actually arrived on chain, says what is wrong with it, and prepares a refund.
It never holds keys or funds, has no backend and no analytics.

Name: `payment-arrivals`. Kotlin package root and Maven group: `io.github.antik21.arrivals`. Licence: Apache-2.0.

## Modules

| Module | Type | Contents |
|---|---|---|
| `:core` | Kotlin/JVM, no Android | request URIs, amounts, addresses, RPC client, payment detection, reconciliation, refund transaction building |
| `:nfc` | Android library | Type 4 NDEF tag emulation that serves the request URI |
| `:sample` | Android app, Compose | reference receiver app, **devnet only in every build type** |

Code rules are in `CLAUDE.md`, decisions in `docs/adr/`.

Data flow: `RpcTransport` → `RpcClient` → detector (transactions to observed transfers) → `Reconciler` (pure) → application state.
Storage of orders, transfers and cursors is an interface the application implements. Clock and randomness are injected.
`web3-solana` types do not appear in the public API, so the SDK can be replaced.

Where to add things: a new problem type goes to the reconciler and its table below; a new network call to `RpcClient`;
a new way to hand over the request (besides QR and NFC) becomes a separate module that takes the request URI.

MWA is used only in `:sample`, so the library does not force a wallet dependency. `:core` depends on `web3-solana`, OkHttp, kotlinx.serialization and coroutines only.

## Core model

- `TokenAmount(baseUnits: ULong, decimals: Int)`. Parsing from user text is exact: no floating point anywhere, too many decimals is an error, overflow is an error.
- `Token(mint, decimals, symbol)`. One accepted token per order; classic Token program only. Token-2022 mints are rejected explicitly.
- `Cluster(name, rpcUrl, genesisHash)`: the client can check that the RPC serves the expected cluster.
- `PaymentOrder(id, recipient, token, amount, reference, createdAt, expiresAt, label, message, memo)`. `reference` is 32 bytes from a CSPRNG and unique per order.

## Request URI

`solana:<recipient>?amount=&spl-token=&reference=&label=&message=&memo=` per the Solana Pay v1 spec.
Encode with percent-encoding (space is `%20`, never `+`); the parser accepts both. Amounts: no exponent, leading zero below 1, no trailing noise.

## Detection

Two sources, polled at `confirmed`:

1. `getSignaturesForAddress(reference)`: transfers meant for the order.
2. `getSignaturesForAddress(recipient token account)`: transfers that carry no known reference ("stray").

Both paginate until a persisted cursor. For each new signature, `getTransaction` with `jsonParsed` and `maxSupportedTransactionVersion: 0`.
What arrived is computed from **token balance changes of the recipient's own token account**, never from instruction order:
wallets add compute-budget instructions, and transfers can be nested in other programs.

Rules:

- `meta.err != null`: ignored as a payment.
- The account must be the derived associated token account of the recipient for the accepted mint; owner and mint are checked. Missing `pre` balance means 0.
- Another token or SOL arriving at the recipient under this reference is reported as `WrongAsset`, never as paid.
- A reference is public once shown. Anybody can attach it to junk or failed transactions, so every signature is examined and none of them can hide a valid one.
- A signature counts at most once, across all orders. One transaction that carries references of several orders is not credited to more than one: it is flagged `Ambiguous`.
- `finalized` is tracked separately. A signature that disappears before finality (fork) moves the order back and is reported.
- RPC errors, rate limits (429 with `Retry-After`) and missing data never turn into "not paid": the state is `Unknown` until a complete scan succeeds.

## Reconciliation (the reason this library exists)

`Reconciler` is a pure function: `(orders, observedTransfers, now) -> ReconciliationResult`. No I/O, no clock, deterministic, order-independent.

Per order: `status` and `issues`.

| Status | Meaning |
|---|---|
| `AwaitingPayment` | nothing valid yet, not expired |
| `Expired` | nothing valid, past `expiresAt` |
| `PartiallyPaid(received, missing)` | valid transfers sum to less than the amount |
| `Paid(confirmation)` | sum reached exactly or more; `confirmation` is `Confirmed` or `Finalized` |

| Issue | Meaning | Suggested action |
|---|---|---|
| `Overpaid(excess)` | one payment above the amount | refund the difference |
| `DuplicatePayment(signature, amount)` | a further transfer after the order was already covered | refund it |
| `LatePayment(signature)` | block time after `expiresAt` | receiver decides: accept or refund |
| `WrongAsset(signature, mint or SOL, amount)` | other asset under this reference | refund by hand |
| `Ambiguous(signature)` | one transaction names several orders | review by hand |

Late transfers do count toward the received sum (the money is there), and always raise the issue. Transfers with unknown block time are not called late.
Ordering is by slot, then by position returned from RPC, then by signature, so that "first" and "duplicate" are stable.
Transfers without any known reference form `strayTransfers`, with `candidateOrders` whose missing amount matches exactly. They are never attached automatically.

## Refunds

`RefundBuilder` returns an unsigned transaction: idempotent creation of the payer's token account when needed, `TransferChecked`, memo `refund:<order id>`.
The refund target is the **owner of the debited token account**, not the fee payer. When several owners were debited or none can be determined, the builder refuses and asks for an address.
The caller signs it through a wallet. The library never sees a private key. Refund amount can not exceed what that transfer delivered minus what was already refunded.

## NFC

`HostApduService`, AID `D2760000850101`, Type 4 Tag, one NDEF URI record with the request URI. Handles chunked READ BINARY and wrong offsets or lengths with proper status words.
The tag is empty when no request is active. Preferred service is set only while the receiver screen is in front.
Known limits, to be stated in the README: an iPhone does not open `solana:` from a tag; an Android wallet opens only if it declares `NDEF_DISCOVERED` for `solana:`. No wallet has been verified yet.

## Sample app

A small design system package comes first: colours, typography, spacing, shapes and shared components in light and dark. Screens use only its values.

Screens: setup (receiving address by wallet connection or typed), new request (amount, note), request (QR, NFC, live status), history, order details (transfers, issues, refund), about.
Orders, transfers and cursors are in Room. Uniqueness of signature per order set is a database constraint.
A permanent "Devnet, test tokens only" banner. No mainnet option in code or settings. The receipt says it is not a fiscal document.
Survives process death: scanning resumes from stored cursors.

## Toolchain

Gradle 9.7.1, AGP 9.4.1, Kotlin 2.4.10, JDK 21, compileSdk 37, targetSdk 36, minSdk 26. Versions in `gradle/libs.versions.toml`, exact, no ranges.

## Acceptance

1. `:core` unit tests cover every row of both tables above, plus pagination, 429, malformed JSON, lookup-table accounts, u64 limits, and URI vectors from the spec.
2. `:nfc` APDU logic is testable on the JVM and covered, including a URI above 255 bytes and chunked reads.
3. `./gradlew build` passes for debug and release, lint and static analysis have no errors, no code file is above 400 lines (checked by the build), R8 is on for the release sample.
4. The main scenario runs on an emulator against devnet: request, payment, paid status, history, refund.
5. No secret, key or keystore in git. No network host except the configured RPC.
6. An independent review has no open serious finding.
