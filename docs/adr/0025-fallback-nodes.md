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

**Stored positions.** A cursor or resume point is deleted only on that verdict. A node that cannot go on from it (it
does not know it, or its history ends too late to confirm the end) reads the address from the top beside it, each
such node for itself, since another of them may not know where it stands. What a side read finds counts; it replaces
the stored position only once its end is confirmed. One whose end was not confirmed then asks only for what is newer
than its own reading. Side reads live in memory: after a restart they are read again. So a node that is dead for good
does not keep new payments unseen, and one that serves a few pages per scan gets to the end.

**One scan's work.** Histories are one queue, least recently served first. A scan reads at most 500 transactions of
them: each read, the side reads too, first gets an equal share, then what is left goes to the reads the share stopped.
So a long history, which anybody can make by naming a reference, does not keep new payments of the others unseen.

**Turns** are decided in one place. An address that got a page goes to the back. One that got none keeps its turn if
others got theirs before it: the failure may be a node's share of requests running out, and passing would put it
behind them for ever. One left unanswered when asked first stays behind the next 2, 4, … 64 times that its silence
ends a scan, so a hanging one does not spoil every other scan.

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
| Empty page after `before` | With several nodes, the node must know that signature |
| Unknown cursor | Dropped when every node answers that it lacks it; its slot stays as the floor |
| How far was read | A finalized slot is asked for before the head is listed, and the node listing it must be at that slot. A read to the end stores it, also for an address with nothing finalized: later pruning below it changes nothing |
| Listed and read | A transaction must be in the slot it was listed in, so two forks are never combined |
| A node that hangs | Remembered for that address or transaction, whatever the other nodes said about it |
| Status check of stored transfers | The node's context slot against the finalized slot |
| Slots and block heights | Refused when far above the node's own `getSlot`: a stored one would be demanded for ever |

`getFirstAvailableBlock` is the first complete block of the node's ledger, or of its long-term storage when that
reaches further (Agave `rpc.rs`, `blockstore.rs`); public devnet supports it (2022). It costs one request per node and
scan, one more for the block time unless the history starts at 0 or before the cursor, and one `getSignatureStatuses`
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
- With several nodes, if none answers `getSignatureStatuses`, a paged read cannot end, and what a hanging transaction
  hid stays hidden until one does. The orders stay `Unknown`.

Rejected: trusting that a node which knows the boundary has everything older (it does not); asking only one node for
a whole read (a read then dies with its node, and one node can be short on its own); a health framework; asking all
nodes and comparing; storing which node served a read; a list of URLs in `Cluster`.

**Whose nodes.** Only Solana's own public devnet endpoint is named here. Its
[documentation](https://github.com/solana-foundation/solana-com/blob/main/apps/docs/content/docs/en/references/clusters.mdx)
(read 2026-12-28) offers it to developers for testing, with 100 requests per 10 seconds and IP, limits that may change,
possible ledger resets, and not for production. No commercial provider is suggested: the terms of a provider bind
whoever configures it.
