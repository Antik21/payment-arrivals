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
| R9 | Orders or reading positions are lost: process death, rotation, update of the app, full disk | Kill at every step of the main scenario; database migration test once a second schema exists | E, P |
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
| R22 | A transfer that disappeared shows only as a status moving back | `BoardTest.aVanishedTransferIsToldOnItsOrder`, `RoomStoreTest.aNoticeSurvives…`, `NoticeTest` | U, E |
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


### Bad nodes and configuration

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R59 | A node's `Retry-After` overflows the caller or stops polling for a day | `HostileAnswerTest` (Retry-After cases) | U |
| R60 | A huge, compressed, deeply nested or odd answer ends the process or is believed | `HostileAnswerTest`, `ForeignInputPropertyTest` | U |
| R61 | A node that sends a byte at a time holds a scan and its lock for ever | `HostileAnswerTest.…drips bytes…`, `…noCallTimeout…` | U |
| R62 | Something thrown inside a request leaves the caller waiting or ends the app | `HostileAnswerTest` (interceptor, broken body) | U |
| R63 | A wrong URL, genesis hash or decimals surfaces only in the middle of a scan | `ConfigurationTest` | U |
| R64 | A fallback of another cluster, behind or with less history, takes back what is known or closes a gap | `ScannerFailoverTest`, `FailoverPropertyTest` | U |
| R97 | A node with a shorter history, alone or taking over a read, completes an order or moves a reading position | `ScannerNodeMixTest`, `FailoverPropertyTest` | U |
| R79 | A hang on one node is lost behind the other's 429, or a position only a dead node knows keeps payments unseen | `ScannerNodeMixTest`, `HangPropertyTest`, `FailoverPropertyTest` | U |
| R80 | A listing of one fork and a transaction of another make an unpaid order paid | `ScannerNodeMixTest`, `FailoverPropertyTest` | U |
| R81 | An impossible slot or block height is stored and demanded for ever | `ScannerNodeMixTest`, `HostileAnswerTest` | U |
| R82 | OkHttp posts a send twice and a landed refund is reported refused; a stale connection fails a request | `RepeatedSendTest` | U |
| R83 | An allowed answer, or a long backlog, exhausts a phone's heap | `HostileAnswerTest` (elements, accounts), `ScannerPositionTest` (cap, smaller pages) | U |
| R84 | A refund or a search asks a silent node at every step | `RefundNodesTest` | U |
| R85 | After a restart a refund nobody has asked about yet is said to be under way | `RefundCheckTest.aRefundIsNotCalledChecked…`, `RefundScreenTest.beforeItsFirstCheck…` | U |
| R86 | A node that serves a few pages loses its progress to one that does not know where it stands | `ScannerPositionTest`, `FailoverPropertyTest` | U |
| R87 | An order read to its end turns `Unknown` when the node forgets older history | `ScannerPositionTest` | U |
| R88 | After an outage a payment shows late: the pause under way runs out although the connection is back, or a silent node is asked only every minute | `OutageTest`, `DeviceNetworkTest`, `NodeFailureTest`, `ShowCodeRouteTest.onlyTheRequestScreen…`; airplane mode on a device | U, E |
| R89 | Network news, a rotation or the shorter pause turns into a loop or hammers a node that refused | `OutageTest` (flapping, subscription, rotation, 429 and `Retry-After`, rounds in ten minutes) | U |
| R90 | Leaving and returning, or a rotation during a round, gets round a rate limit | `OutageTest` (stop and return, `Retry-After`, rotation), `NodeFailureTest.aRateLimitWithoutASaidTime…` | U |
| R91 | A note edit over the limit does nothing and nothing says why | `NoteLimitTest.aRefusedPasteSaysWhy`, `emojiAreCounted…` | U |
| R92 | One long history takes every scan and payments of other orders go unseen | `ScannerShareTest` | U |
| R93 | A page or an account over the size limit stops a search or a scan for ever | `ScannerPositionTest`, `RefundPageTest`, `AddressKindTest` | U |
| R94 | The floor passes a payment that is only confirmed, and a node that begins above it calls the order unpaid | `ScannerSideReadTest.theFloor…`, `FailoverPropertyTest` | U |
| R103 | An old entry that cannot be read, or an unfinished read, keeps new entries from being listed until a restart | `ScannerDiscoveryTest`, `FailoverPropertyTest` | U |
| R104 | A store that writes half a change drops a lost transfer but keeps a position past it | `ScannerStoreTest` | U |
| R105 | A store filled on one cluster is used on another, and test money shows an order paid | `ReviewedSurfaceTest` | U |
| R106 | The transfer of an order no longer passed is offered as payment of a new one | `ClosedOrderTest` | U |
| R107 | A scan is cancelled after its write and a vanished payment is never told | `ScannerNoticeTest` | U |
| R108 | A message of another library, or refused input, carries a key into a log | `ReviewedSurfaceTest` | U |
| R109 | The amount to refund and the amount already refunded are swapped | does not compile: `AlreadyRefunded` | U |
| R110 | A store returns its live map, and a scan reads its own writes | `ScanStoreContractTest` | U |
| R111 | The payment that closed an order comes back after histories are read again and is shown as a further one, so it is refunded | `CloseTest`: rereading, later format, repeated and cut-short close | U |
| R112 | Closing hides a payment the application never saw, or an unfinal one, or drops an unread notice | `CloseTest` | U |
| R113 | A request for the rest asks for what was received | `RemainderRequestTest` | U |
| R114 | A second equal partial refund is taken for the first | `EarlierRefundsTest` | U |
| R115 | The file store of the storage page loses an order, a transfer or a contract rule | `StorageExampleTest` | U |
| R116 | A node that serves a few requests per scan never has a payment found or an order complete | `ScannerQuotaTest`, `ScanPropertyTest` | U |
| R117 | A node leaves a fork between two pages, and a paid order is shown expired with its slot read past | `ScannerForkTest` | U |
| R118 | Steady traffic makes every scan read hundreds of transactions again | `ScannerTrafficTest` | U |
| R119 | Closing one order loses the notice about another, or a late payment of a closed order is not shown | `CloseTest` | U |
| R120 | One transfer naming two closed orders is listed twice and refunded twice | `CloseTest` | U |
| R121 | The example closes without saving the transfers, or treats a refused order as closed | `UsageExampleTest` | U |
| R122 | With real slot numbers a scan needs more requests than documented, or an absurd finalized slot is stored | `ScannerQuotaTest` | U |
| R123 | An order is closed on a result that saw its transfer unconfirmed or with another amount | `CloseTest` | U |
| R124 | One node that does not know an entry of an earlier scan answers an empty page, and older payments are skipped | `ScannerForkTest` | U |
| R95 | A node whose history was briefly short makes a read skip the older entries | `ScannerSideReadTest.aHistoryShort…`, `FailoverPropertyTest` | U |
| R96 | The reads from the top take every page a node gives, and a gap below is never read | `ScannerSideReadTest.anAddressThatOnlyErrs…`, `FailoverPropertyTest` | U |
| R98 | A stored entry is corrupt or from another version: a crash, or a position past a payment that is no longer stored | `ScannerStoreTest` | U |
| R99 | An order the application forgot to scan reads as not paid | `ScannerStoreTest.anOrderTheScanWasNotGiven…`, `ReconcilerTest` | U |
| R100 | A `toString` puts a node key, a response body or an order's texts into a log; a refund's bytes are changed from outside | `PublicSurfaceTest` | U |
| R101 | A call from the main thread parses or hashes on it | `PublicSurfaceTest` | U |
| R130 | The upgrade of the database loses an order, a refund or a notice | `UpgradeTest`, from the exported schema 1 | U |
| R131 | After the upgrade an order paid before shows as unpaid or expired, or asks for money again | `UpgradeTest.aPaidOrderIsUnchecked…`; `StoredFirstTest` | U |
| R132 | A refund of a payment not read again disappears from its order or receipt, or can be made a second time | `UpgradeTest.refundsOfAPayment…`, `…onceReadAgain…`, `RefundScreenTest.anOpenRefund…`, `ReceiptAndRefundTest` | U |
| R133 | A cancelled payment is acknowledged to the library before the app stored it, or its notice is lost | `NoticeTest.aDisappearance…`, `RoomStoreTest.aNoticeSurvives…` | U |
| R134 | Values beyond one cursor window or thousands of keys are cut or refused | `RoomStoreTest.valuesBeyondOneCursorWindow…` (Robolectric; by hand on a device) | U |
| R135 | A refusal of the library reaches the person as log text or not at all | `StoredFirstTest.everyRefusal…` | U |
| R136 | Payments stored for another network crash the app, are shown, or are deleted | `NoticeTest.aStoreOfAnotherNetwork…` | U |
| R137 | A history read the node broke off passes as "no refund was sent" | `RefundDamageTest.aReadTheNode…`, `…whatABrokenRead…` | U |
| R138 | A damaged row that is no signature stops the app or settles a refund by itself | `RefundDamageTest.aDamaged…`, `NoticeTest.rowsThatAre…` | U |
| R139 | A refund record that names no payment lets the same money be signed again | `RefundDamageTest.aDamagedTransferSignature…`, `DamagedRecordScreenTest`, `RefundScreenTest.aDamagedRecord…` | U |
| R140 | A landed refund with a damaged signature is counted twice | `RefundDamageTest.aLandedRefundWithADamaged…` | U |
| R141 | A notice that cannot be written hides the stored orders, is acknowledged, or leaves orders checked | `NoticeTest.storedOrdersStay…`, `…anOrderIsNotChecked…` | U |
| R142 | The app shows payments over a store of another network | `OtherNetworkRouteTest` | U |
| R143 | A failed upgrade leaves half a database, or loses a refund caught in the wallet | `UpgradeTest.anUpgradeThatFails…`, `…refundsCaught…`, `…aDamagedRow…` | U |
| R144 | A damaged landed refund takes the transaction of an open one, whose money is then offered again | `RefundAmbiguityTest` | U |
| R145 | Two assets of one transaction vanish and only one is told | `NoticeTest.bothAssets…` | U |
| R146 | The dialog about a damaged record hides that it can still land, or a card shows an empty memo | `RefundScreenTest.theDialogSays…`, `…aCardWithoutAMemo…` | U |
| R147 | SOL and USDC of one transaction: the USDC refund does not open, or one row shows the other's refund or mark | `TwoAssetsTest`, `RefundScreenTest.twoAssets…` | U |
| R65 | Changing nodes reads a doubt as never landed, or a possibly sent refund as refused | `NodeChoiceTest` | U |
| R66 | Devices ask a public node in step, or the spread breaks a floor or hides a code | `PollerTest.theSpread…`, `eachPause…`, `CodeFreshnessTest.theLongestSpread…` | U |
| R67 | An unexpected exception in a poll, a page or the wallet ends the app or silently ends the checks | `PollerTest.aPollThatThrows…`, `FaultsTest`, `RefundFaultsTest` | U |
| R68 | A full disk: something is sent or shown that was not stored | `RefundFaultsTest`, `FaultsTest.aFullDisk…`, `aPaymentThatCouldNotBeStored…` | U |
| R69 | The app is left right after signing and the refund is later called not sent, or made twice | `RefundFlowTest` (killed process, expired blockhash); ADR 0027; by hand on a device | U, E |
| R70 | The first node fails or a configured one serves another network unnoticed | `FallbackNodeTest`, `AboutNodesTest`, `EndpointChoiceTest.fallbacks…` | U, E |
| R71 | State that comes back late overtakes typing: characters are lost or reordered, and another valid address or amount is used | `FieldTextTest` (late state, a real input connection, cursor, Go key); `adb shell input text` with the CPU loaded | U, E |
| R72 | An `Error` is swallowed: the poller is dead or the refund form locked while the app looks alive | `UnexpectedTest.anErrorInAnAppCoroutine…` | U |
| R73 | A check of a refund fails and the card goes on saying that the refund is under way | `RefundCheckTest` (also notes that must go or stay), `RefundScreenTest.aRefundThatCouldNotBeChecked…` | U |
| R74 | A timeout inside the wallet or the node is taken for the app's own cancellation and told as a storage failure | `RefundCheckTest` (timeouts, own cancellation) | U |
| R75 | A key typed as Sign or Create is pressed stays in the field: the screen shows another amount than is used | `LateKeyTest`, `LeavingNewRequestTest.aKeyThatBeats…` | U, E |
| R76 | A text the app set does not reach its field, so a refused address or a used amount stays on screen | `LateKeyTest` | U |
| R77 | A paste or a composing keyboard at the note's limit silently cuts or damages text, or the keyboard stops working | `NoteLimitTest`; by hand with a real keyboard | U, E |
| R78 | A release log or the list of foreign nodes shows an address, a URL or a key, or a node goes unnamed | `UnexpectedTest.aReleaseLog…`, `FallbackNodeTest.aNodeIsNamed…` | U |

### Release of the library

| # | What can go wrong | How it is checked | Level |
|---|---|---|---|
| R150 | The public API changes without anybody noticing | `checkKotlinAbi` in `build`, proven by changing a signature in a copy (ADR 0035) | U |
| R151 | The published POM or metadata misses a dependency, so a consumer does not compile or crashes | `scripts/consumer-check.sh`: JVM and Android projects built from `build/repo` only; the main path is run | U |
| R152 | R8 in a consumer's application removes what the library needs | The same, in full mode: the JVM path is run after R8; the Android service keeps its name | U, P |
| R153 | A consumer with an older Kotlin cannot build | The consumer with the lowest promised Kotlin (`scripts/release-bundle.sh`) | U |
| R154 | An artifact carries a secret, a local path or a personal detail | The contents of jars, AAR and POMs are read before a release | U |
| R155 | The release script reports success for a step that did nothing, or signs other files than the checked ones | `scripts/checks.sh`; tried with a stand-in Gradle in a copy | U |

## Main scenario, automated

On the local network with a test wallet, from a clean install:

1. Set the receiving address, create a request, read the QR code back and compare it with the order.
2. Pay it exactly: `Paid`, first confirmed, then finalized.
3. Pay other orders partly, too much, twice, late and with another token: each shows its own state and issue.
4. Refund: the unsigned transaction is signed by the test wallet, sent, and the payer's balance grows by exactly that amount.
5. Kill the app between steps 1 and 2 and between 3 and 4: nothing is lost or repeated.

Library steps run without a device as an integration test. The same scenario then runs through the screens on the project's own emulator.
Devnet repeats steps 1, 2 and 4 once with test tokens. Done on 2 January 2027, see the [test report](test-report.md).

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
