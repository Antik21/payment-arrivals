# 12. Surfpool for local network tests, devnet as the reference

2026-12-27. Accepted.

`:core:localNetworkTest` runs the payment and refund scenarios against an offline Surfpool 1.12.0. It is not part of
`check`: the binary is not a Gradle dependency. Keys, mints and the node's genesis hash are made anew in each run.
Transactions are serialized by the tests, not by the SDK the library uses.

**Where Surfpool differs from devnet.** The library follows devnet; `NodeShapeTest` pins these.

| | Devnet | Surfpool 1.12.0 |
|---|---|---|
| Unknown `before` in a history | error -32020 | empty list |
| Unknown `until` | error -32020 | ignored, whole history |
| `minContextSlot` in `getTransaction` | error -32016 | ignored |
| `transactionIndex` | sent | absent |
| `confirmed` before `finalized` | a matter of seconds | none: a block is final once made |

So a lost cursor, the order inside a slot and the `Confirmed` stage rest on unit tests. The network test of the last
relabels the node's listings.

**Refund status.** `blockHeight` is the finalized one, and `signatureStatus` reports `Failed` only once finalized:
anything less could allow a second refund of a transfer whose first refund still lands. A node behind the height's
slot cannot answer `Unknown`.
