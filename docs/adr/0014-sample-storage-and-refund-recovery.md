# 14. The sample records a refund before the wallet opens

2026-12-27. Accepted.

Money sent twice is the worst outcome of the app. A process can die, a wallet can stay silent and a node can lose an
answer at any step, so what was done must be on disk before the next step.

**Storage.** Room, one database per cluster (named by its genesis hash), rollback journal so that a commit is synced.
`ScanStore.apply` is one transaction. Orders are inserted before their code is shown; a reference is unique.
A transfer that disappeared is kept as a notice on its order in the same transaction.

**Refund.** A record is reserved in one transaction that refuses a second open refund of the same transfer and anything
above what it delivered. It holds `lastValidBlockHeight` before the wallet opens. The signature and the signed bytes
are stored before sending; a retry sends the same bytes.

| State | Meaning | Another refund |
|---|---|---|
| `Signing` | wallet asked | no |
| `Signed` | signature known, outcome open | no |
| `Undetermined` | nobody can tell | no |
| `Landed` | on chain | of what is left |
| `Failed` | on chain with an error, nothing moved | yes |
| `Void` | declined, or proven never to land | yes |
| `Dismissed` | the person states no money left, after a warning, once it can no longer land | yes |
| `Reported` | the person found it in the wallet | of what is left |

**What the person may say.** "It was found" is taken at once and counts as refunded. "It was not sent" is offered only
once the blockhash is dead by chain height, and the node is asked again before closing: `StillPossible` refuses,
`Landed` records it as landed. Without a signature the question is put with a signature nothing has, so that the answer
says only whether the height has passed. For what a wallet sent by itself, under a blockhash it may have replaced,
this bound is not proof, hence the warning.

**The screen cannot repeat it.** The form is saved only until a signature is asked for. It is closed when a refund of
its transfer appears or changes, and `RefundFlow.send` refuses unless the refunded sum equals the one the person saw.

The outcome comes from `RpcClient.transactionOutcome` (ADR 0020). A record found in `Signing` with no wallet session
becomes `Undetermined`: the wallet may have sent it. `DidNotLand` closes a record only when the app saw the signed
bytes: a wallet that sent by itself may have replaced the blockhash.

**Cost.** The outcome can prove a loss for about a minute. An app closed for longer leaves `Undetermined`: the
memo search below may still find the refund, but seeing nothing proves nothing and the person checks the wallet.

**The excess is the order's.** Received minus price minus every settled or open refund, on any of its transfers
(`excess`). Late payments count, transactions naming several orders do not. Notices count confirmed payments too;
a suggested amount counts finalized ones only, since a confirmed payment can vanish. An order with an excess suggests
only what is left of it, on the payments the library names as the excess,
and nothing once it is back; one without suggests all the chosen transfer has left.

**What a person said is checked.** "Found it" shows amount and full address and is refused when the chain has no such
transaction or it failed. `Reported` and `Dismissed` records with a signature are asked about once a minute: landed and
failed are taken from the chain; "not there" returns a reported one to `Void`, or to `Undetermined` when the blockhash
may not be ours. The history
is searched first (below).

**Search by memo** (`RefundLookout`, over `RefundFinder`, ADR 0021). Records of one transfer with the same
destination and amount share a search. Every finalized transaction is counted exactly once, by its signature: the
record that named that signature takes it, then the oldest open, `Dismissed` or `Reported` record that the app did not
sign itself; a taker becomes `Landed`; what is left over gets a record of its own. Equal refunds are
interchangeable, so the total is right without asking which is which. A later record without a transaction stays open.
"Found it" records `Reported` and no signature, so a later search can still prove it.

It runs for open records the app did not sign or get back; for `Dismissed` and `Reported` ones for an hour (a
blockhash lives two minutes, nodes index within a few more); right before a statement closes a record; and for every
refund ever asked of the order before another one is offered to the wallet. Anything new ends that
offer (the person reads the form again); a match short of finality holds it back; a history that could not be read
completely (including transactions the node could not return, `UnfinishedRead.unchecked`) is said first, and signing
again goes ahead. A resumed read never counts as complete, so those are read again by the next search from the
newest; cursors live in memory only. After an unfinished read the first statement only says so.
The earliest time is the block time of the refunded transfer, not the phone's clock; unknown, it is the epoch.
Pace per destination and amount: at once, then every 30 s for five minutes, then every 5 minutes, while the app is
on screen. After five minutes of `StillPossible` the card says the network cannot answer. A record past its window is
still asked about, every minute for an hour and every 10 minutes then.

**Beyond the excess.** An amount larger than the finalized excess still to return, on an order that had an excess or
has already had a refund, needs a second yes saying why.

**Other references.** The library refuses the order's own reference as a destination; the app refuses any order's.

**Schema.** Nothing was released, so it stays version 1. Earlier debug builds used `arrivals-<cluster>.db` with another
schema under the same version, which Room refuses to open; the file is now `payments-<cluster>.db`. An older install
starts empty and its old file is left in place.

