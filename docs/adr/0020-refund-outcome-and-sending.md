# 20. The library says whether a refund can be repeated

2026-12-27. Accepted.

A second refund built while the first can still land, or has landed, sends the money twice. "Unknown after expiry" is
not enough to rule that out: a node without that part of the history answers the same, and Agave turns a long-term
storage error into null. A rule in a comment left this to every application.

`RpcClient.transactionOutcome(signature, lastValidBlockHeight)` answers `StillPossible`, `Landed`, `Failed`,
`DidNotLand` or `Undetermined`. `DidNotLand` needs no status in an answer with history search, asked at `finalized`, from a node surely past
the last block that could hold the transaction, at most 140 blocks after `lastValidBlockHeight`.

**Why 140.** The only history every node keeps, whatever its ledger settings and storage, is the status cache: 300
rooted blocks (`MAX_ROOT_ENTRIES = MAX_RECENT_BLOCKHASHES` in Agave `runtime/src/status_cache.rs`; the same is
documented for `getSignatureStatuses`). It is part of snapshots, so a restarted node has it. A transaction lands at
most `MAX_PROCESSING_AGE = 150` blocks before its last valid height, so until 150 blocks after that height a landed
one is still cached. Ten are spare.

**What validators really answer.** Releases 3.0 to 4.1 (`rpc/src/rpc.rs`) have no `commitment` in
`getSignatureStatuses`: they read the processed bank and then rooted history. Later source honours it. The request
stays `finalized`, and the rule holds for both:

- success or failure counts only when the answer itself says `finalized`;
- a status that is there but not final is `StillPossible`;
- the processed bank contains the finalized chain the node follows, so absence there is no weaker;
- its slot is ahead of the finalized one, which raises the upper bound on the node's height. The window then ends
  earlier, by the blocks between processed and finalized (about 30 where finality takes that long): 110 blocks
  instead of 140 after `lastValidBlockHeight`.

A node stuck on a minority fork is outside this, as it is outside any answer of one node.

**Ask again or give up.** `Undetermined` is answered only when the finalized height itself is past the window:
it only grows, so no later answer can prove an absence. An answering node too far behind or ahead to vouch is
`StillPossible`, because another answer may. Answering `Undetermined` there let an app close a refund that had
landed as "not sent". A node stuck as a whole answers by where it stopped, which may stay `StillPossible` for as long as it is stuck; an
app should let a person step in after a while. `Undetermined` may still turn into `Landed` or `Failed` on a node
that has the history.

**Cost.** The window is about a minute, less when blocks get faster. An application that asks later gets
`Undetermined` and a person checks the sending wallet. That wallet's token account history was not added as a second
source: it comes from the same ledger and storage that may be missing.

**Assumes** an Agave-like RPC that reads its status cache first. A service answering from its own index gives no such
guarantee.

**Sending.** `sendTransaction` takes bytes signed elsewhere, so that the signature can be stored first and a lost
answer repaired by sending the same bytes. Preflight stays on. The library still holds no key.
