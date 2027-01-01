# Several nodes of one cluster

With one address, a node that is down, limited or stuck on one transaction stops the checks. `RpcClient` now takes
`fallbacks`: further transports of the same cluster. With none it behaves as before.

**Choice.** The node that answered last is asked first, the next one only when it fails. No health checks, scores or
background work. One scan, search or refund build remembers which nodes were silent, rate limited or foreign and does
not ask them again, so each silent node costs one timeout per operation: N × 15 s with the default transport.

**Cluster.** Each node reports its genesis hash before anything else it says is used. A foreign one answers nothing;
it is named in `ScanReport.failures` when met and by `checkNodes`, and asked for its hash again next time, as a single
node is.

**What moves to the next node:** no answer, any HTTP error status, 429, an answer that is too large or unreadable,
a missing transaction, and node errors in general (behind, unhealthy, history not kept, unknown signature). **What does
not:** errors about the request itself (-32700, -32600, -32602, a failed preflight or signature check) and a
transaction version the library cannot read. When all fail, the caller gets the failure that allows the least: a send
that may have happened, then "unknown signature", then a rate limit. "Unknown signature" is said only when every
configured node answered so: one that did not answer may still know it.

**Two reads of an address.** Discovery is apart from completeness, so nothing old can hide something new:

- The **top read** runs in every scan. It starts at the newest entry and stops where an earlier read began.
- The **read below** asks again for the entries that could not be read and closes the *gaps*: the stretches a top read
  left behind when it was cut short. A gap is stored as where its top read began and the entry it got down to.

Stored per address: the mark the next top read stops at (a finalized slot and the newest final entry at or below it),
the gaps, and the unread entries by signature. An entry that cannot be read is put on that list and passed: it keeps
the history incomplete, never the read from going on. Past 1000 unread entries a read stays where it is. An entry
that is not final is not listed as unread, it is above every mark and is met again.

A node that cannot go on from the bottom of a gap (it does not know it, or its history ends too late to confirm the
end) leaves it to another one; there are no private positions per node. The gap is dropped, and the top reads that
stretch again, only when every node answers that it lacks its bottom. At most 4 gaps are kept; the oldest is dropped
first and the read above it goes on through it.

The stop is the newest final entry *at or below* the finalized slot. One listed above it, landed between the two
requests, cannot be kept with that slot, and stopping at an older one would read everything above it again each scan.

**Requests a scan needs.** Progress is saved after every page, so a node that serves only a few requests in a scan is
enough if they cover one step: three (the finalized slot, a page, a transaction). Up to five on a node that no longer
keeps its first block (the slot, an empty page, the signature it went on from, `getFirstAvailableBlock`,
`getBlockTime`), and six while a vanished payment is stored: its status has to be answered in the scan that completes
the order, and with exactly five the two can keep missing each other. The payment itself is found with fewer. The genesis hash is asked once before the first scan. Below three nothing is ever found. With fallback
nodes the finalized slot costs a `getSlot` more, and stored transfers that are not final yet take more.

**One scan's work.** At most 500 transactions of histories are read: each read first gets an equal share, then what is
left goes to the gaps the share stopped. So a long history, which anybody can make by naming a reference, does not
keep new payments of the others unseen.

**Turns.** All top reads go first, least recently served first, then the reads below in the same order. One read below
goes ahead of the tops only when every top read had its turn since it last did: otherwise a node that serves few
requests a scan would never let it run. A read that got a page goes to the back. One that got none keeps its turn if
others were asked before it: the failure may be a node's share of requests running out, and passing would put it
behind them for ever. So does one whose only page could not be used because the scan ended at the next request, for
the transaction or to confirm the end; asked first of all it goes to the back instead, having had all there was. One left unanswered when asked first stays behind the next 2, 4, … 64 times that its silence
ends a scan, so a hanging one does not spoil every other scan.

A scan checks the status of stored transfers and reads histories, in an order that changes only when a node stops the
scan: the step it stopped in goes last. If a rate limit stopped a step that was not first, that step goes first: the
ones before it may have left it one request short in every scan.

**Invariants** of what is stored, whatever the nodes do:

1. A mark never passes an entry that is not finalized.
2. Every entry at or below the mark, and every entry inside a gap, was examined or is listed as unread.
3. A gap is closed only by a read that got from its bottom to the next mark, or to an end its node could confirm.
4. In a scan with requests and time for all of them, every top read is done, whatever is unread or unfinished.
5. A finalized entry once listed stays on the unread list until its transaction is read. Nothing drops it: a node
   that lists a signature it can never serve keeps that address incomplete until the order is closed.

`FailoverPropertyTest` checks their effect on 300 random schedules and, by number, on every other one that broke one.

**Too large** from any node outranks another node's rate limit: the same node is asked for less at once, and a page
that then arrives leaves no failure. The refund search halves its pages the same way.

**One question, one node.** `transactionOutcome` takes the height and the status from the same node and starts over on
another; mixed, they could read as `DidNotLand`. A send goes to the next node with the same bytes only, and if an
earlier node may have taken them its failure outweighs a later refusal.

**A read whose node changes in the middle.** Knowing where a read stands does not prove having what is older, so
every end of a history is checked against the node that gave it:

| Step | Protection |
|---|---|
| Cluster check | Per node |
| How far back | `getFirstAvailableBlock` must be 0, or at most the slot read up to before, or its `getBlockTime` at least an hour before the oldest order concerned. Otherwise the order stays incomplete and `strayScanComplete` false. With one node too |
| Next page of a history | `minContextSlot`: a node that is behind refuses |
| Empty page after `before` | The node must know that signature: with several nodes always, with one when the entry is not final or was listed in an earlier scan, as a node that left that fork may answer "nothing" rather than an error |
| Empty page after an entry that is not final | Not taken for the end while an older entry was read before: another fork does not have it |
| Unknown bottom of a gap | The gap is dropped when every node answers that it lacks it; the top reads it again |
| How far was read | A finalized slot is asked for before the head is listed, and the node listing it must be at that slot. A read to the end stores it, also for an address with nothing finalized: later pruning below it changes nothing |
| Listed and read | A transaction must be in the slot it was listed in, so two forks are never combined |
| A node that hangs | Remembered for that address or transaction, whatever the other nodes said about it |
| Status check of stored transfers | The node's context slot against the finalized slot |
| Slots and block heights | Refused when far above the node's own `getSlot`: a stored one would be demanded for ever. The finalized slot is compared only with fallback nodes, where another can be asked; with one node the page that names it as `minContextSlot` checks it, and nothing is stored before that page |

`getFirstAvailableBlock` is the first complete block of the node's ledger, or of its long-term storage when that
reaches further (Agave `rpc.rs`, `blockstore.rs`); public devnet supports it (2022). It costs one request per node and
scan, one more for the block time unless the history starts at 0 or before the mark, and one `getSignatureStatuses`
per address read in pages. The hour covers clocks and a node whose pruning is just behind the order.

Surfpool names the slot it started at as the first block, so orders made within an hour of its start stay `Unknown`
on it; the local network tests answer 0 for it. No exception is made in the library: from outside this looks like a
node that has pruned.

A node that keeps too little, or lacks these methods, still lists payments it has, and they count; orders without
enough stay `Unknown` and `failures` says where the node's history begins. A new order on a node that keeps a day of
history is unaffected.

**Not protected.**
- A node that answers falsely within the protocol, or has holes in its ledger.
- One address in front of backends that keep different amounts of history: page and first block can come from two.
  This is not exotic: a public address is often a balancer over several backends.
- A node that prunes past the last scan unseen leaves a gap: the order is `Unknown`, rightly, not `Expired`.
- A node that prunes past the floor between its answer about the first block and a later page of the same scan.
- A device clock more than an hour fast when an order is made.
- If no node answers `getSignatureStatuses`, a read that has to confirm its end cannot: those orders stay `Unknown`.
- A gap whose bottom only a node that is gone could confirm as unknown stays: the addresses keep their orders
  `Unknown` while new payments are still seen.

Rejected: trusting that a node which knows the boundary has everything older (it does not); asking only one node for
a whole read (a read then dies with its node, and one node can be short on its own); a health framework; asking all
nodes and comparing; storing which node served a read; a list of URLs in `Cluster`.

**Whose nodes.** Only Solana's own public devnet endpoint is named here. Its
[documentation](https://github.com/solana-foundation/solana-com/blob/main/apps/docs/content/docs/en/references/clusters.mdx)
(read 2026-12-28) offers it to developers for testing, with 100 requests per 10 seconds and IP, limits that may change,
possible ledger resets, and not for production. No commercial provider is suggested: the terms of a provider bind
whoever configures it.
