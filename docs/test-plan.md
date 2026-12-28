# Test plan

The aim is to find real defects early. Test counts and coverage percentages prove nothing on their own.
Results go to `docs/test-report.md`: version, what ran where, outcome, screenshots, known defects, and what was not checked.

## Rules

- A check runs at the cheapest level where the defect is visible: unit, then local network, then emulator, then phone.
- Code that parses foreign data or calculates is also tested with random input and general properties.
- A test of an important rule is proven once by breaking that rule in a copy and seeing the test fail.
- Every defect found gets a failing test first, then the fix.
- A flaky test is fixed, or removed with a written reason. It is never rerun until it passes.
- The finished build is tested by someone who did not write it, given the risks and scenarios but not the author's conclusions.

Levels: **U** unit on the JVM, **L** local Solana network (Surfpool, offline), **E** emulator, **D** devnet, **P** real phone.

## Risks

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R1 | An unpaid order shows as paid: failed transaction, wrong mint, wrong recipient, someone else's token account, own funds moved, one transaction for two orders | A case for each; property: credited amount never exceeds what the recipient's token account gained | U, L |
| R2 | A real payment is lost: paging, rate limit, lagging or partial node, junk flood on a public reference, node change, crash between scans, new transaction version | Fault-injecting node; property: after any sequence of faults followed by enough healthy scans, every payment is found | U, L |
| R3 | "Could not check" is shown as "not paid" | Every RPC error and partial answer gives `Unknown`; the screen says so in words | U, E |
| R4 | A paid order silently goes back, or a vanished transfer still counts | Lagging node and dropped transaction | U |
| R5 | A refund goes to the wrong wallet: exchange, market maker, changed owner, program address | Ambiguous payer always asks for an address; the address is shown before signing | U, L, E |
| R6 | A refund is sent twice or exceeds what arrived | Property: refunds of one transfer never exceed it; double tap, app killed after sending, expired blockhash, timeout from the wallet | U, L, E |
| R7 | A tap hands over another order's amount or an old request | Two request screens, closed request, change during a read | U, P |
| R8 | Amounts are wrong: decimals, u64 limits, locale, rounding | Random amounts survive parse, URI and chain unchanged; device locale with a decimal comma | U, L, E |
| R9 | Orders or cursors are lost: process death, rotation, update of the app, full disk | Kill at every step of the main scenario; database migration test once a second schema exists | E, P |
| R10 | The app reaches mainnet or an unexpected host | Genesis hash check; search of the release APK for mainnet hosts; recorded network traffic | U, E |
| R11 | Release build differs from debug after R8 | Main scenario repeated on the release build | E, P |
| R12 | Hostile text in a request, memo or token name breaks parsing or the screen | Random input to the URI and NFC parsers; very long and right-to-left text on screens | U, E |
| R13 | The payer pays twice because checks failed after the first payment and the code is still offered | Pay, then break the network: after repeated failures the code and the NFC request are gone, and return only by a deliberate action; one failed check does not hide the code; the second payment, if made, is reported as a duplicate | U, E, P |

### Sample app

Test names are classes in `sample/src/test` (and `src/testDebug`); they run with `:sample:testDebugUnitTest`.

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R14 | A code is shown for an order that was not saved, so its reference is lost with the process | `BoardTest.anOrderThatWasNotSavedNeverShows`, `ViewModelTest.theOrderIsStoredBeforeItsScreenIsOpened` | U |
| R15 | A reference is reused | `BoardTest.referencesAreNeverReused`, `RoomStoreTest.aReferenceIsNeverStoredTwice` | U |
| R16 | The store applies half an update, loses a u64 amount or breaks the `ScanStore` contract | `RoomStoreTest`: `checkScanStore`, a write made to fail in the middle, reopening | U |
| R17 | A typed "1,000" or "1.000" asks for 1 USDC or for 1000 | `AmountInputTest` (with random input and a decimal-comma locale), `ViewModelTest.anAmbiguousAmountCreatesNothing` | U, E |
| R18 | A second refund of a transfer is built while the first can still land | `RefundFlowTest` (double tap, every open state), `RoomStoreTest.refundsOfATransferAreReservedOneAtATimeAndNeverAboveIt` | U, E |
| R19 | The process dies at any step of a refund and the app forgets it or starts again | `RefundFlowTest.killed…`: a new flow over the reopened database | U, E |
| R20 | An outcome nobody knows is taken for "not sent" | `RefundFlowTest`: `onlyAProvenLossAllowsAnotherRefund`, `noAnswerAfterAskingStaysOpen`, `whatTheWalletSentItselfIsNeverProvenLost` | U |
| R21 | The wallet changes the transaction, answers for another account or never answers | `WalletTest`, `RefundFlowTest.aChangedTransactionIsNotSent`. The account check inside `MwaWallet` has no unit test | U, E, P |
| R22 | A transfer that disappeared shows only as a status moving back | `BoardTest.aVanishedTransferIsToldOnItsOrder`, `RoomStoreTest.aVanishedTransferIsRememberedUntilItReturns` | U, E |
| R23 | A status or code from before a break or a restart is stated as current | `BoardTest`: `anOldAnswerIsNotRepeatedAfterABreak`, `aReopenedOrderOffersNoCodeBeforeItWasChecked` | U, E |
| R24 | Polling runs in the background, hammers a failing node, or skips orders of an old receiving address | `PollerTest`, `BoardTest.everyOrderIsScannedAlsoAfterTheAddressChanged` | U, E |
| R25 | A build is pointed at a public node by an intent, or a release build at any other node | `EndpointChoiceTest` (debug); release APK search | U, E |
| R26 | A dependency adds components or permissions to the release app | Merged release manifest read before a build is shown | E |

| R27 | A form from before a refund (restored after a killed process, or left open) sends it again | `DetailsViewModelTest`: `aRestoredForm…`, `signingDropsTheSavedForm`, `aFormOpenWhileARefundSettlesIsClosed`, `typingAfterAnUnanswered…`; `RefundFlowTest.aRefundSeenDifferentlyFromTheStoreIsNotBuilt` | U, E |
| R28 | A person closes a refund as not sent while it can still land | `DetailsViewModelTest.notSentIsRefused…`, `RefundStatementTest.aDismissalAsksTheChainFirst`, `RefundScreenTest` (a second yes) | U, E |
| R29 | A settled excess or duplicate still asks for a refund and prefills the whole payment | `DetailsViewModelTest.aRefundedExcessSettlesTheNoticeAndPrefillsNothing` | U, E |
| R30 | A legacy wallet is told to send, or silence after asking is taken as a refusal | `SigningTest` | U, P |

| R31 | An address from a wallet, or a mistyped one, is stored without the person seeing it | `ViewModelTest.anAddressIsStoredOnlyWhenAccepted`, `aConnectedWalletAlsoWaitsForTheYes` | U, E |

| R32 | A node that accepts and never answers keeps the code on screen (R13) | `BoardTest.aNodeThatStopsAnswering…`, `aNewOrAReopenedOrder…`, `aSlowNodeThatAnswers…`, `PollerTest.checkAgain…`, `NodeClientTest` | U, E |
| R33 | Every wallet request authorizes from zero, and may get another account | `AuthorizationTest` | U, E |
| R34 | A notice asks to refund what an unresolved refund may already have sent | `DetailsOutcomeTest.theNoticeSays…`, `RefundScreenTest.theNoticeLeadsToTheChoices` | U, E |

### Refunds in the library

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R35 | A node that lags or runs ahead makes a landed refund look final and unproven, so it is closed as not sent | `TransactionOutcomeTest`: every mix of height and node distance; only the finalized height closes the window | U |
| R36 | A forged memo makes a refund look sent: wrong amount, mint, destination, account or signer, failed transaction | `RefundFinderTest`: a memo alone proves nothing; a forgery and a real refund on the local network | U, L |
| R37 | A search that stopped early or saw nothing is taken for "not sent" | `RefundFinderTest`: page limit, rate limit, unreadable history; `MemosTest` with random input | U |

| R38 | The excess of an order is returned twice, through two of its transfers | `ExcessTest` (property), `DetailsOutcomeTest.refundingOneOfTwo…`, `anExcessSplit…`, `anOpenRefundOnOnePayment…` | U, E |
| R39 | A wrong statement about an undetermined refund stands although the chain says otherwise | `RefundStatementTest.whatWasTaken…`, `whatTheChainDoesNotHave…`, `RefundScreenTest.sayingItWasFound…` | U, E |
| R40 | Another order's reference is taken as a refund address | `RefundStatementTest.theReferenceOfAnyOrder…` | U |
| R41 | The refund sheet keeps saying "sent" after the outcome is known | `DetailsOutcomeTest.theOpenSheetFollows…` | U, E |
| R42 | A refund the wallet sent itself is missed, counted as another record's, or closed on an unfinished or unfinal search | `RefundSearchTest`, `RefundScreenTest.aStuckNode…`, `theDialogSaysThat…` | U, E |
| R43 | A fast phone clock hides our own refund, or money that left is not counted, or counted twice, after wrong answers and late visibility | `RefundSearchTest.aFastPhoneClock…`, `RefundCountingTest`, `RefundPropertyTest` | U |
| R44 | An answer got before the node went silent is stamped as fresh and puts "awaiting" and the code back | `BoardStaleTest` | U, E |
| R45 | A token account, mint or program becomes the receiving address, and the money cannot be spent | `NodeChecksTest` | U, E |
| R46 | A wrong phone clock expires a request at once or calls a payment in time late, and a refund is suggested | `ClockWarningTest`, `DetailsChoicesTest.aLatePayment…` | U, E |
| R47 | A second order is made for one sale because the code of the first cannot be opened again | `DetailsChoicesTest.theCodeCanBeOpened…`, `RouteTest` | U, E |
| R52 | A clock set back makes an old answer fresh and brings its code back | `CodeFreshnessTest` (clock cases) | U |
| R53 | One order that always fails slows the rounds until the codes of the others vanish, or a rotation restarts a slow round | `CodeFreshnessTest.oneDeadOrder…`, `PollerTest.aScreenThatComesRightBack…` | U, E |
| R54 | A warning, refusal or check from an earlier visit of the form creates an order, also for an address since changed | `LeavingNewRequestTest` | U |
| R55 | Digits of another script are refused, or the field and the button show different numbers | `AmountInputTest.theDigitsAndDecimalSeparator…`, `ViewModelTest.theFieldTheButton…`, `DetailsViewModelTest.theRefundAmount…`; the field itself on a device | U, E |
| R56 | A refund whose answer was lost is told as not sent | `NoAnswerTest`, `SendFailureTest` | U |
| R57 | Back from the background the old code is drawn or published over NFC before the new state arrives | `ComingBackTest` | U, E |
| R58 | Back from sleep the old pause goes on and "Could not check" is shown though nobody asked the node | `PollerTest.whatWentStale…`, `CodeFreshnessTest.comingBack…` | U, E |

### Silent node, addresses and time in the library

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R48 | A silent node makes a scan take minutes, or one hanging address, status check or transaction hides anything else | `ScannerSilenceTest`, `ScannerHangTest`, `UnansweredTest`; `HangPropertyTest`; silence among the faults of `ScanPropertyTest` | U |
| R49 | Something that only looks like a wallet is judged one, also a token account not yet created | `AddressKindTest`; real accounts in `AddressScenarioTest` | U, L |
| R50 | The chain's clock is unreadable or absurd and is used anyway | `AddressKindTest` (clock cases); `AddressScenarioTest` reads it from a node | U, L |
| R51 | A refund the fee payer cannot afford is told as "no connection" | `SendTransactionTest`, `FeePayerScenarioTest`: the structured reason at each balance boundary | U, L |

## Main scenario, automated

On the local network with a test wallet, from a clean install:

1. Set the receiving address, create a request, read the QR code back and compare it with the order.
2. Pay it exactly: `Paid`, first confirmed, then finalized.
3. Pay other orders partly, too much, twice, late and with another token: each shows its own state and issue.
4. Refund: the unsigned transaction is signed by the test wallet, sent, and the payer's balance grows by exactly that amount.
5. Kill the app between steps 1 and 2 and between 3 and 4: nothing is lost or repeated.

Library steps run without a device as an integration test. The same scenario then runs through the screens on the project's own emulator.
Devnet repeats steps 1, 2 and 4 once with test tokens.

## Local network: how to run

Needs a [Surfpool](https://docs.surfpool.run) binary (tested with 1.12.0) and JDK 21:

```sh
./gradlew :core:localNetworkTest -Psurfpool=/path/to/surfpool   # or set SURFPOOL
```

Without the path the task is skipped. Each test class starts its own offline node on free loopback ports with a new
genesis hash and stops it afterwards. What Surfpool cannot show is listed in
[ADR 0012](adr/0012-local-network-tests.md).

## Screens

Light and dark theme, font scale 2.0, small phone, landscape, TalkBack order and labels, no network, slow network.
Screenshot comparison is added only if the screens stop changing and it earns its upkeep.

## Real phones

- **Phone without NFC:** install, main scenario by QR code, camera reads the code from the screen, NFC hint says it is unavailable, rotation, background and killed process, release build.
- **Two phones with NFC, one with a wallet:** tap opens the request with the right amount and reference; tap after closing gives nothing; request changed between two taps; locked phone; wallets are listed with version and result, failures included.
- **Wallets** are installed by their owner and hold no money. Only this app is installed or removed; other apps, data and settings are not touched.

NFC, third-party wallets and camera reading cannot be checked on an emulator. Until done on phones they are reported as not checked.

## When

Unit tests on every change. Unit, local network, lint and release build before each commit to `main`. Emulator and phone runs before a build is shown to anyone.
