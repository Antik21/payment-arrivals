# Test report

Version 0.1.0, 28 December 2026. Devnet and local test networks only, test tokens only.
Row numbers (R…) refer to the [test plan](test-plan.md). This report has no screenshots.

The testing and the reviews described here were done by AI agents. The agents that tested and reviewed had not
written the code. No person outside the project has reviewed or tested it yet.

## Automated

| What | Where | Size |
|---|---|---|
| Unit tests of `:core` | JVM | 231 |
| Unit tests of `:nfc` | JVM | 45 |
| Unit and screen tests of `:sample` | JVM, Robolectric | 297 |
| Payment, refund and address scenarios | local Solana node, Surfpool 1.12.0 | 29 scenarios |
| Random model tests of the scanner and of refunds | JVM | included in the unit tests |

Surfpool differs from devnet. A lost cursor, the order inside a slot and the `Confirmed` stage rest on unit tests
([ADR 0012](adr/0012-local-network-tests.md)).

## On an emulator

Android 16 (API 36), debug build, local node, and a test wallet for Mobile Wallet Adapter that is not part of this
repository. These runs were done by hand or by script against the running app; they are not a test suite in the
repository.

| Checked | Result | Rows |
|---|---|---|
| Request 10, paid 6; the screen asks for 4; paid 6 more: 2 over | refund of 2 from the marked payment; shop balance 12, then 10 | R6, R38 |
| Refund signed with the network off | "Refund not confirmed … may have been sent"; sent once when the network returned | R20, R56 |
| Process killed with the wallet open, and after signing | no second refund | R19 |
| Declined signature, every failure button of the test wallet, wallet uninstalled; double taps | handled; one order, one refund | R18, R21 |
| Node frozen for 85 s, four runs | "Check failed" after about 10 s; code hidden after 26 to 28 s and not back by itself; recovery 2 to 5 s after the node returned | R13, R32, R44 |
| Refund from a wallet without SOL | names SOL as the cause; the same transaction landed after SOL was added | R20, R56 |
| Back from the background after 45 s with a silent node | "Checking", no code | R58 |
| Phone clock two hours off | see the findings below | R46 |
| Token account, mint or program as receiving address | see the findings below | R45 |
| Half-height window, font scale 2.0, dark theme, landscape | see the findings below | R12 |
| Arabic and Russian as the app language (the texts stay English) | see the findings below | R12, R55 |
| Random input events, about 9,000, fixed seeds | no crash, no ANR (before the fixes below) | |

## Release build

Minified, signed with a debug key, on the emulator against public devnet: start, wallet connection, request,
history, airplane mode, killed process, unusual intents; the node override of debug builds has no effect
(R3, R11, R25). After the fixes below, start, wallet connection, a refused token address, a request and polling were
repeated. **No payment was made.**

## Found and fixed

A separate AI tester found seven defects. All are fixed. Six were repeated on the emulator, the
emoji one only in a unit test.

| Defect | Severity | Rows |
|---|---|---|
| A token account was accepted as the receiving address | serious | R45 |
| An answer read before the node went silent was shown as fresh, so the payment code came back | serious | R44 |
| A wrong phone clock made a payment look late | | R46 |
| Words broke in a narrow window | | R12 |
| Layout errors in an Arabic locale | | R55 |
| Wrong advice after a refund without network | | R56 |
| An emoji was cut in half | | R12 |

A separate AI review of these fixes found one new serious defect: a single transaction that the node never
answered for could hide other payments. It is fixed (R48, [ADR 0022](adr/0022-silent-node.md)). The review also
found smaller defects. A second review ran its own random models (6,000 worlds with about 135,000 scans, and
900,000 displays) and saw no lost payment, no double counting and no answer older than the limit. Those runs are
larger than the model tests kept in the repository.

## Not checked

- Payments and refunds on a real phone. On one phone (Samsung SM-S936B, Android 17, release build, devnet) only
  this was checked: start, a typed address, a request with its code, and Android choosing the app's NFC service
  while the code is shown.
- NFC taps and real readers (R7).
- Reading the QR code with a camera.
- Real wallets, Phantom and Solflare included (R21, R30).
- A payment on public devnet through the app; the main scenario on the release build (R11).
- TalkBack with speech; a real split screen.
- Token-2022 on a real node.
- Mainnet: out of scope by design.
- Long use with thousands of orders.

## Known limits

- A shown answer can be up to 84 s old with up to nine orders, and 400 ms older for each further one. A code and
  "Waiting for payment" may stand that long after the payment arrived ([ADR 0015](adr/0015-sample-polling-and-check-state.md)).
- A node with holes in its history can hide a payment that was never seen. The library cannot tell
  ([ADR 0010](adr/0010-scan-progress.md)).
- A history page that always hangs keeps newer entries of that address unread. With more than 256 unsettled
  transfers, a status batch that always hangs keeps the later ones unchecked. A caller that cancels every scan
  before the client's timeout may never get past what hangs first ([ADR 0022](adr/0022-silent-node.md)).
- A transfer without an order's reference is never attached to an order, and the sample does not show it.
- Before Android 13 the system's last picture of the app, with a code that may be out of date, can appear in Recents
  and for a moment on the way back.
- A refund can be proven not to have landed only for about a minute ([ADR 0020](adr/0020-refund-outcome-and-sending.md)).
  Finding no refund by memo proves nothing ([ADR 0021](adr/0021-refund-search-by-memo.md)).
- A smart wallet at a program address cannot be a receiving address; an empty address on the curve is taken on
  trust ([ADR 0023](adr/0023-address-kind-and-cluster-time.md)).
- An address from a wallet app is checked without the node, and a wrong phone clock only raises a warning
  ([ADR 0024](adr/0024-sample-address-and-clock-checks.md)).
