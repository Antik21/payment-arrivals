# Architecture

An open-source Kotlin toolkit for Android apps that **receive** Solana Pay payments.
It builds the request, finds what actually arrived on chain, says what is wrong with it, and prepares a refund.
It never holds keys or funds, has no backend and no analytics.

Name: `payment-arrivals`. Kotlin package root `io.github.antik21.arrivals`, Maven group `io.github.antik21`
(ADR 0037). Licence: Apache-2.0.

## Modules

| Module | Type | Contents |
|---|---|---|
| `:core` | Kotlin/JVM, no Android | request URIs, amounts, addresses, RPC client, payment detection, reconciliation, refund transaction building |
| `:testing` | Kotlin/JVM | `checkScanStore` and other helpers for the tests of an application |
| `:nfc` | Android library | Type 4 NDEF tag emulation that serves the request URI |
| `:sample` | Android app, Compose | reference receiver app, **devnet only in every build type** |

`consumer-check` is a separate build, not a module: it takes the published artifacts from `build/repo` as an
application would (`scripts/consumer-check.sh`). The public API is dumped in `*/api` (ADR 0035). The lowest Kotlin and
JVM are set in ADR 0036, the release steps in [releasing](releasing.md).

Code rules are in `CLAUDE.md`, decisions in `docs/adr/`.

Data flow: `RpcTransport` → `RpcClient` → detector (transactions to observed transfers) → `Reconciler` (pure) → application state.
The application stores its orders itself; the scanner's storage is a map of versioned strings behind `ScanStore`
(ADR 0028). Clock, randomness and dispatcher are injected. The public API follows ADR 0029; `:testing` holds
`checkScanStore`.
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

Both paginate until what an earlier scan read. For each new signature, `getTransaction` with `jsonParsed` and `maxSupportedTransactionVersion: 1`;
a newer version leaves the order `Unknown` with `UnsupportedTransactionVersion`.
What arrived is computed from **token balance changes of the recipient's own token account**, never from instruction order:
wallets add compute-budget instructions, and transfers can be nested in other programs.

Rules:

- `meta.err != null`: ignored as a payment.
- The account must be the derived associated token account of the recipient for the accepted mint; owner and mint are checked. Missing `pre` balance means 0.
- Another token or SOL arriving at the recipient under this reference is reported as `WrongAsset`, never as paid.
- A reference is public once shown. Anybody can attach it to junk or failed transactions, so every signature is examined and none of them can hide a valid one.
- A signature counts at most once, across all orders. One transaction that carries references of several orders is credited to none of them and flagged `Ambiguous`.
- Tokens moved between the recipient's own accounts did not arrive and are subtracted.
- `finalized` is tracked separately. A signature that disappears before finality (fork) moves the order back and is reported. What is stored as read passes only finalized signatures; one that could not be examined is kept and asked again.
- Long histories are read in pages with stored progress, addresses take turns and share what a scan may read (ADR 0025), and a lagging node is made to fail with `minContextSlot` (ADR 0010).
- A transfer that is not finalized is judged by the status of its signature, not by histories. Unknown to a node finalized past its slot,
  it becomes `Dropped`: not counted, kept and asked about again (ADR 0010).
- Every scan reads each history from the top. What an earlier scan left unread below, and entries that could not be
  read, are a separate read: it decides whether a history was read completely, never whether new payments are seen
  (ADR 0025).
- RPC errors, rate limits (429 with `Retry-After`) and missing data never turn into "not paid": the state is `Unknown` until a complete scan succeeds.
- A rate limit, or a request nobody answered, ends the requests of a scan once no node is left; an answered error does not. Addresses not reached keep their turn.
  A transaction nobody answered for is skipped where met and asked again one per scan, after the rest; its order stays incomplete.
  So does an order with a stored, unfinalized transfer whose status the scan did not learn.
  A complete order is known as of the start of the scan at best (ADR 0022).

## Stored data

`ScanStore` is a map of versioned strings only the library reads, bound to one cluster (ADR 0028). A payment that
vanished before finality is stored with the change and reported until `Scanner.acknowledge` (ADR 0032). Transaction
signatures are the `Signature` type.

## Bad nodes

Every answer is foreign data: limited in size and depth, its numbers and texts checked, every call limited in time
(ADR 0026). Node addresses are https, or http to this computer.

`RpcClient` may have fallbacks of the same cluster (ADR 0025). Each proves its genesis hash. The node that answered
last goes first; a silent, limited or foreign one is not asked again within a scan. `transactionOutcome` is answered by
one node from start to end, a send repeats the same bytes only. One silent node costs a scan one timeout; with all
silent it is the sum of their timeouts.

A history counts as read to its end only if the node that said "nothing older" keeps history back to what was read before, or to
an hour before the oldest order; a transaction is believed only in the slot it was listed in.

## Addresses and time

`RpcClient.addressKind` says what is behind an address: `Wallet`, `TokenAccount`, `Mint`, `Program` or `Other`. Only `Wallet` may receive:
on the curve, with no account or a System account without data. `offlineAddressKind` is the part that needs no node, null when only the node can say.
`RpcClient.clusterTime` is the chain's clock, the one block times are on. It may lag or lead real time; `expiresAt` comes from the device (ADR 0023).
`RpcException.NodeError.transactionError` carries the node's structured reason for refusing a transaction.

## Reconciliation (the reason this library exists)

`Reconciler` is a pure function: `(orders, report, now) -> ReconciliationResult`; an order the report does not name as
read completely is not told unpaid. No I/O, no clock, deterministic, order-independent.

It is given every order that was not closed. `Scanner.close` remembers the references of the others and the transfers
counted when they closed; a transfer under such a reference is never in `strayTransfers`, and is in `closedPayments`
unless it was counted (ADR 0031).

Per order: `status` and `issues`.

| Status | Meaning |
|---|---|
| `AwaitingPayment` | nothing valid yet, not expired |
| `Expired` | nothing valid, past `expiresAt` |
| `PartiallyPaid(received, missing)` | valid transfers sum to less than the amount |
| `Paid(confirmation)` | sum reached exactly or more; `confirmation` is `Finalized` once finalized transfers alone cover it |
| `Unknown` | the order's history was not read completely and what was read does not cover it |

| Issue | Meaning | Suggested action |
|---|---|---|
| `Overpaid(signature, excess)` | one payment above the amount | refund the difference |
| `DuplicatePayment(signature, amount)` | a further transfer after the order was already covered | refund it |
| `LatePayment(signature)` | block time after `expiresAt` | receiver decides: accept or refund |
| `WrongAsset(signature, mint or SOL, amount)` | other asset under this reference | refund by hand |
| `Ambiguous(signature)` | one transaction names several orders | review by hand |

Late transfers do count toward the received sum (the money is there), and always raise the issue. Transfers with unknown block time are not called late.
Ordering is by slot, then by position returned from RPC, then by signature, so that "first" and "duplicate" are stable.
Transfers without any known reference form `strayTransfers`, with `candidateOrders` whose missing amount matches exactly and that existed at the block time, give or take a minute between the device and chain clocks. They are never attached automatically.

## Refunds

`RefundBuilder` returns an unsigned transaction: idempotent creation of the payer's token account when needed, `TransferChecked`, memo `refund:<order id>:<signature of the refunded transfer>`, a long id cut.
The destination must not exist yet or be a System account without data; the mint, the reference, programs and sysvars are refused unread.
The refund target is the `payer`: the single owner of the debited token accounts, unchanged by the transaction and its only signer,
and only for a transfer that carries the order's reference. Otherwise, sponsored fees included, the builder asks for an address (ADR 0011).
A program address is refused. The result carries `lastValidBlockHeight`. The wallet signs, the application stores the signature, then
`RpcClient.sendTransaction` sends the signed bytes; the same bytes are the safe retry. Another refund of the same transfer is built only after
`RpcClient.transactionOutcome` answered `Failed` or `DidNotLand`; `Undetermined` goes to a person (ADR 0020).
A wallet that sent the refund itself leaves no signature: `RefundFinder` searches for it by memo and checks the
transaction. A match proves the money moved; no match proves nothing (ADR 0021).
Only a `Finalized` transfer can be refunded: a confirmed one can still vanish, and the refund would be a loss.
The caller signs it through a wallet. The library never sees a private key. Refund amount can not exceed what that transfer delivered minus what was already refunded.

## NFC

`HostApduService`, AID `D2760000850101`, Type 4 Tag, one NDEF URI record with the request URI. Handles chunked READ BINARY and wrong offsets or lengths with proper status words.
`:nfc` takes the URI as a string and does not depend on `:core` (ADR 0008).
A session serves the message taken at application SELECT; once the request changes or is withdrawn, it gets `6986` until it selects the application again. The service requires an unlocked device.
The tag is empty when no request is active: the application closes its publication when the request leaves the screen, until then the tag is readable in the background too. Only the current publication can empty the tag. Preferred service is set only while the receiver screen is in front.
Known limits, to be stated in the README: an iPhone does not open `solana:` from a tag; an Android wallet opens only if it declares `NDEF_DISCOVERED` for `solana:`. No wallet and no real reader has been verified yet.

## Sample app

A small design system package comes first: colours, typography, spacing, shapes and shared components in light and dark. Screens use only its values.
The look is Material 3 Expressive with a fixed brand scheme; `graphics-shapes` draws the one shape morph, for a final payment (ADR 0013).

Screens: setup (receiving address by wallet connection or typed), new request (amount, note), request (QR, NFC, live status), history, order details (transfers, issues, refund), about.
A permanent "Devnet, test tokens only" banner. No mainnet option in code or settings. The receipt says it is not a fiscal document.

| Package | Contents | Android |
|---|---|---|
| `logic` | board of orders, poller, refund flow, amount input, the interfaces they need | no |
| `screen` | ViewModels: event, processing, immutable state | `ViewModel` and `SavedStateHandle` only |
| `present`, `model` | logic results to what a screen shows | string ids only |
| `data` | Room and preferences | yes |
| `chain`, `wallet` | `:core` and Mobile Wallet Adapter behind the `logic` interfaces | `wallet` |
| `ui`, `designsystem`, `navigation` | Compose, routes, NFC publication, screen kept on | yes |

`Graph` wires one process: one database per cluster, one `Scanner`, one refund flow. Order status comes only from
`Reconciler` over the transfers of the last scan, or of `Scanner.stored()` before the first one; only an order with a
fresh complete scan is passed as complete. Library calls are main-safe, so the app wraps none in a dispatcher.

- **Storage and refunds:** ADR 0014 and 0033; orders are never closed (ADR 0034). The Room store is a key/value table and passes `checkScanStore`;
  schemas of both versions are in `sample/schemas`, and the upgrade is tested from version 1.
- **Notices:** a disappeared transfer is stored and shown before it is acknowledged to the library; one that cannot be stored is shown with a warning (ADR 0033).
- **Damaged refund records:** never a reason to offer money again without asking (ADR 0033).
- **Another network's store:** one screen says so; nothing is retried or deleted.
- **Receiving address:** typed or from a wallet, it is shown in full and stored only when accepted. Old orders keep the address they were created with.
- **Address and clock checks:** ADR 0024. A token account, mint or program is not accepted. When the phone and the chain differ by more than 5 minutes the app warns before it creates a request; it does not block.
- **Text fields:** the field owns its text (`TextFieldState`) and reports each edit inside the edit. A value from the
  model is taken before the first edit, or under a new `revision` when the app sets the text.
  A key that arrives after Sign or Create was pressed also raises the revision, so that the field shows what is used.
  An edit that would take the note past 140 units is refused as a whole, so nothing is cut; the field
  counts them.
- **Open refunds:** the card says that one is under way only after the chain was asked about it in this run of the app.
- **Fallback nodes:** `Endpoint.DEVNET` is the one list, empty for now; debug builds take `fallbackUrls`. About names
  a node of another network by host.
- **No background refund check:** ADR 0027.
- **Polling and "Could not check":** ADR 0015. The visible code and the NFC publication both depend on `offeredCode`.
- **Wallet:** ADR 0016. The app never holds a key. Refunds of an order are signed by the account that received it.
- **Network:** devnet and the devnet USDC mint, genesis hash verified. A debug build also accepts a node on the same computer by intent extras; a release build has no such code.
- **Permissions:** `INTERNET` for the node; `NFC` for the tag; `ACCESS_NETWORK_STATE` to notice that the connection
  returned (ADR 0015). Backup is off.

Known limits: transfers without a reference are not shown; every order is scanned in every round, so with about 40 or more orders on a rate-limited public node a new order often shows "could not check" ([ADR 0034](adr/0034-sample-keeps-orders-open.md)); there is no way to delete orders; a wallet that sends a refund itself may replace the blockhash, so for it the recorded height does not bound when the transaction can still land, and the warning before "It was not sent" is the only guard.

### Running against a local node

Needs [Surfpool](https://docs.surfpool.run) (1.12.0), an emulator and a Mobile Wallet Adapter wallet that signs without sending.

```sh
surfpool start --offline --no-tui --no-deploy --no-studio --host=127.0.0.1 --port=8899 \
  --genesis-hash=cGfHiC6Kgg3FpFZvgwGcswsCRtp4aBP2fzuXRQPizuN

./gradlew :sample:testDebugUnitTest --tests '*LocalPayer' -PlocalPay=setup      # creates the test mint
./gradlew :sample:installDebug
adb shell am start -S -n io.github.antik21.arrivals.sample/.MainActivity \
  --es rpcUrl http://10.0.2.2:8899 \
  --es genesisHash cGfHiC6Kgg3FpFZvgwGcswsCRtp4aBP2fzuXRQPizuN \
  --es mint US517G5965aydkZ46HS38QLi7UQiSojurfbQfKCELFx

# pay the request on screen: the URI is what a QR reader gives
./gradlew :sample:testDebugUnitTest --tests '*LocalPayer' "-PlocalPay=solana:…"
```

`LocalPayer` makes a new payer, gives it and the recipient test SOL and sends one transfer with the request's references.
The extras hold for one process: after the process ends, start it with the same command, or it opens devnet and its database.

## Toolchain

Gradle 9.7.1, AGP 9.4.1, Kotlin 2.4.10, JDK 21, compileSdk 37 (`:sample` uses 37.1, which Compose 1.13 requires), targetSdk 36, minSdk 26. Versions in `gradle/libs.versions.toml`, exact, no ranges.

## Acceptance

1. `:core` unit tests cover every row of both tables above, plus pagination, 429, malformed JSON, lookup-table accounts, u64 limits, and URI vectors from the spec.
2. `:nfc` APDU logic is testable on the JVM and covered, including a URI above 255 bytes and chunked reads.
3. `./gradlew build` passes for debug and release, lint and static analysis have no errors, no code file is above 400 lines (checked by the build), R8 is on for the release sample.
4. The main scenario runs on an emulator against devnet: request, payment, paid status, history, refund.
5. No secret, key or keystore in git. No network host except the configured RPC.
6. An independent review has no open serious finding.
