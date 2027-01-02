# Test report

Version 0.1.0, 2 January 2027. Devnet and local test networks only, test tokens only.
Row numbers (R…) refer to the [test plan](test-plan.md). This report has no screenshots.

The code, the tests and the reviews were made by AI agents. No human reviewer from outside the project has reviewed
or tested it.

**Final review of `:core`:** finished on 1 January, by an agent that did not write the code. No serious finding is open. The last
round found one wrong number in the README, now corrected.

## Automated

A full build with the release variant, Android Lint and ktlint passed on 1 January on the code of this version. No test
failed.

| What | Where | Size |
|---|---|---|
| Unit tests of `:core` | JVM | 371 |
| Unit tests of `:testing` | JVM | 17 |
| Unit tests of `:nfc` | JVM | 45 |
| Unit and screen tests of `:sample` | JVM, Robolectric | 429, 1 skipped (see below) |
| Payment, refund and address scenarios | local Solana node, Surfpool 1.12.0 | 29 of 29 passed |

The skipped test is a payer that is run by hand.

The authors also ran the random scan model (`ScanPropertyTest`) with 10,000 scenarios, seeds 0 to 9999, and saw no
violation. A reviewer ran 4,000 other scenarios. The tests in the repository run fewer.

Surfpool differs from devnet. A lost cursor, the order inside a slot and the `Confirmed` stage rest on unit tests
([ADR 0012](adr/0012-local-network-tests.md)).

## Release preparation

1 January, on an uncommitted tree on top of `ceb85cc`. Nothing was published outside this computer.

- `./gradlew build` passed, with the public API check of the three library modules.
- A changed public signature in a copy failed `checkKotlinAbi` in all three (R150). A changed nullability, `suspend`
  result or type argument did not: the check cannot see them ([ADR 0035](adr/0035-public-api-check.md)).
- With `payment-arrivals-testing` 0.1.0 and `payment-arrivals-core` 0.2.0, published in a copy, a consumer fails to
  resolve.
- The release script, with a stand-in Gradle and `gpg` in a copy, stopped on a skipped task, a module without tests, a
  file changed by the signing step, a subkey signature, a dirty tree and a bad changelog date (R155).
- `scripts/release-bundle.sh --unsigned` passed: 15 files in the bundle. [`consumer-check`](../consumer-check) built
  from `build/repo` only; its JVM path (scan with a fake node, reconcile, close, refund) ran before and after full-mode
  R8, over a fake transport and over `OkHttpRpcTransport` to a server on the same computer (R151, R152).
- Lowest Kotlin: 2.1.0 on the JVM, 2.2.10 for Android; 2.0.21 fails
  ([ADR 0036](adr/0036-lowest-kotlin-and-jvm.md)).
- Jars, AAR, POMs and module files were read: no local path, e-mail address or name of a person from this project.
  The Dokka scripts inside the `javadoc` jars carry their authors' copyright lines (R154).
- The signing step signed all 15 files with a disposable key, which was sent nowhere, and `gpg` accepted them. A reviewer
  went through [releasing](releasing.md) with it up to the upload.
- Not checked: signing with a real key; the upload and the validation by Central; the consumer's Android application
  on a phone; older Android Gradle plugins; a Maven (not Gradle) consumer.

On an API 36 emulator the release build (R8) of the `consumer-check` application gave "paid 4.5, closed, refund of 526
bytes" over a fake transport and over `OkHttpRpcTransport` to a server on the same computer. No crash was logged.

## On an emulator

Android 16 (API 36), debug build, local node, and a test wallet (fakewallet) that is not part of this repository.
These runs were made against the running app. They are not a test suite in the repository.

### 1 January

| Checked | Result | Rows |
|---|---|---|
| Request 10, paid 6 and 6 | "Partly paid", then "Paid and final" with one issue to review (2 over) | R6 |
| The only node silent for 110 s, a payment made meanwhile | "Could not check"; the payment shown 7 s and 37 s after the node returned, in two runs | R13, R32, R88 |
| The first node silent, a fallback alive | 7 s | R70 |
| Airplane mode for 110 s | 10 s after it was turned off | R88 |
| Update of an installed earlier build (database schema 1) | kept: a paid order with an excess, a final refund of 2 USDC, the address, an open order; a payment made while the app was closed was found | R130, R131 |
| Silent node right after the update | the paid order showed "Checking", then "Could not check", never unpaid; "Paid and final" once the node answered | R131 |
| Refund of 2 USDC after paying 12 for 10 | "Refunded", final; still shown after the app was restarted | R6 |
| Refund after a restart, when the test wallet gave another account | refused, "Nothing was sent" | R21, R33 |

No crash was logged.

### 28 December, on the earlier version

A refund after an overpayment, a refund signed without network, a killed process during a refund, declined and failed
signing, double taps, a frozen node, a wrong phone clock, a token account as receiving address, narrow and large-text
screens, Arabic and Russian app language, and about 9,000 random input events. These runs were not repeated on 1
January.

## Release build

On 1 January: minified, signed with a debug key, on the emulator against public devnet. Start, test wallet connection and a
request, which showed "Waiting for payment". No payment was made.

On 28 December: minified, signed with a debug key, on the emulator against public devnet. Start, wallet connection
with the test wallet, a request, history, airplane mode, a killed process. **No payment was made.**

## Found and fixed

### 28 December

A separate AI tester found seven defects. Two were serious: a token account was accepted as the receiving address
(R45), and an old answer shown as fresh brought the payment code back (R44). The others: a wrong phone clock, broken
words in a narrow window, the Arabic layout, wrong advice after a refund without network, a cut emoji. A review of
the fixes found that one transaction the node never answered for could hide other payments (R48). All of these are
fixed. The emoji fix has a unit test only. Later reviews found more, listed below.

### Since then: bad nodes and the new library API

Added: limits on the size and time of every answer, fallback nodes, and a check of how far back a node's history goes
([ADR 0025](adr/0025-fallback-nodes.md), [ADR 0026](adr/0026-bounds-on-foreign-input.md), R59 to R99). The store,
the public types and the closing of orders are new ([ADR 0028](adr/0028-opaque-scan-store.md) to
[ADR 0034](adr/0034-sample-keeps-orders-open.md), R100 to R147).

Serious defects found by reviews and checks. Each is fixed and has a test:

| Defect | Rows |
|---|---|
| A payment was never found when the node limited the number of requests | R116 |
| A change of fork could show a paid order as expired | R117 |
| An old entry that could not be read kept a new payment from being seen | R103 |
| After an order was closed, its lawful payment could come back as an extra one, to be refunded | R111 |
| In the sample, a damaged refund record could allow the same refund twice | R139, R144 |
| In the sample, the USDC refund did not open when the same transaction also brought SOL | R147 |

## Public devnet and a phone

On 2 January, with Circle's devnet USDC. The payer was a script with its own test key, not a wallet app. Balances of
all three accounts were then read from the chain and matched.

| Scenario | Where | Result |
|---|---|---|
| Exact payment of 2 USDC | Samsung Galaxy (SM-S936B), Android 17, minified release build | `Paid and final` 11 s after the chain reported it: [transaction](https://explorer.solana.com/tx/5N2sXVQgaguiQFUc5su3zFwzzFSBBkRVUfK9sVSrVPjZS1EUgXgrM79kSN27jbNN4mGhWHcYEZysa5psYYrF7ro2?cluster=devnet) |
| 1 of 3 USDC, app killed, then 3 more while it was closed | the same phone and build | `Partly paid`, after a cold start `Paid and final` with 1 USDC overpaid: [first](https://explorer.solana.com/tx/G7jwg5eYfRpA828HKTeb6DbpV3m8q5rU4WT1pzeErQ5U8U9pPnyAZN87uLiKA534xYYUGdsHxRAfNj3y8gKtp1w?cluster=devnet), [second](https://explorer.solana.com/tx/3tCNCB7fXTbUR48FLeqAixszT6y8y6QtFuXyCyBtozXTgc5iLmBxBcQj56Bf1FJ2HZAVNWmVFBPygvTR2RPjHxbz?cluster=devnet) |
| 1 of 3 USDC, then 4 more, refund of the 2 USDC excess | emulator, debug build, test wallet `fakewallet` | refund final, payer got exactly 2 USDC back: [refund](https://explorer.solana.com/tx/3bdX6dEDhFRQrpFoQZ85M7WvVPezPYhdp5gQs7rCHdM5xDB3TdVVLTokiWaFDryGapvE4L3HgDYTkrigRowdctq6?cluster=devnet) |

The QR codes were read from screenshots, not by a camera.

## Not checked

- A refund on a phone: it needs a wallet app there. Phones other than the one above; rotation and lost connection on
  a phone.
- NFC taps and real readers (R7).
- Reading the QR code with a camera.
- Real wallets (R21, R30).
- TalkBack with speech; a real split screen.
- The new dialogs of the sample on a screen. They have component tests only.
- Token-2022 on a real node.
- Mainnet: out of scope by design.

## Known limits

- The demo does not close orders. With 40 or more older orders on a public node, a new order is "could not check"
  much of the time, and its code is hidden then ([ADR 0034](adr/0034-sample-keeps-orders-open.md)).
- One gap of the update: a payment shown as not yet final by the earlier version, and cancelled before the new one
  first read it, is not announced ([ADR 0033](adr/0033-sample-store-upgrade.md)).
- A node that refuses after a few requests in each scan has to allow three of them, five if it no longer keeps its
  first block, six while a vanished payment is stored, and one more with fallback nodes. With fewer, payments are not found or orders never complete ([known limits](limits.md)).
- A transaction that a node lists and no node can serve keeps that history incomplete until the order is closed. The
  demo never closes orders.
- A node with holes in its history can hide a payment that was never seen.
- A shown answer can be up to 84 s old with up to nine orders, and 400 ms older for each further one
  ([ADR 0015](adr/0015-sample-polling-and-check-state.md)).
- A transfer without an order's reference is never attached to an order, and the sample does not show it.
- Before Android 13 the system's last picture of the app, with an outdated code, can appear in Recents.
- A refund can be proven not to have landed only for about a minute ([ADR 0020](adr/0020-refund-outcome-and-sending.md)).
  Finding no refund by memo proves nothing ([ADR 0021](adr/0021-refund-search-by-memo.md)).
- A smart wallet at a program address cannot be a receiving address
  ([ADR 0023](adr/0023-address-kind-and-cluster-time.md)).
