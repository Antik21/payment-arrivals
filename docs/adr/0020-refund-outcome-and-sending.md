# 20. The library says whether a refund can be repeated

2026-12-27. Accepted.

A second refund built while the first can still land, or has landed, sends the money twice. "Unknown after expiry" is
not enough to rule that out: a node without that part of the history answers the same, and Agave turns a long-term
storage error into null. A rule in a comment left this to every application.

`RpcClient.transactionOutcome(signature, lastValidBlockHeight)` answers `StillPossible`, `Landed`, `Failed`,
`DidNotLand` or `Undetermined`. `DidNotLand` needs a `finalized` answer with history search, from a node surely past
the last block that could hold the transaction, at most 140 blocks after `lastValidBlockHeight`.

**Why 140.** The only history every node keeps, whatever its ledger settings and storage, is the status cache: 300
rooted blocks (`MAX_ROOT_ENTRIES = MAX_RECENT_BLOCKHASHES` in Agave `runtime/src/status_cache.rs`; the same is
documented for `getSignatureStatuses`). It is part of snapshots, so a restarted node has it. A transaction lands at
most `MAX_PROCESSING_AGE = 150` blocks before its last valid height, so until 150 blocks after that height a landed
one is still cached. Ten are spare.

**Cost.** The window is about a minute, less when blocks get faster. An application that asks later gets
`Undetermined` and a person checks the sending wallet. That wallet's token account history was not added as a second
source: it comes from the same ledger and storage that may be missing.

**Assumes** an Agave-like RPC that reads its status cache first. A service answering from its own index gives no such
guarantee.

**Sending.** `sendTransaction` takes bytes signed elsewhere, so that the signature can be stored first and a lost
answer repaired by sending the same bytes. Preflight stays on. The library still holds no key.
