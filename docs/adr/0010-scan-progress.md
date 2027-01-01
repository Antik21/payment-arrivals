# 10. Histories are read in turns, and progress is stored

2026-12-27. Accepted.

Anybody can flood a reference, and public nodes rate limit. A scan that restarts long reads or always begins with the
same address can leave a payment unread for ever.

**Store contract** (replaced by ADR 0028; what is stored about reading, and the order of reads, by ADR 0025). Per address one `HistoryState(cursor, resume, readOrder, cursorSlot)`, replaced as a whole by
`apply`, together with the transfers it was derived from, in one transaction. A null `cursor` or `resume` is a value
and must overwrite the old one. `removed` is applied before `saved`. A transfer is identified by signature, recipient
and asset, `associated` included, and a saved one replaces the stored row. `checkScanStore` tests an implementation.

**Lagging nodes.** Next pages require `minContextSlot` of the newest slot the read listed, histories with confirmed
transfers that of their slots, `getTransaction` that of the listed slot.

**Transfers that are not finalized** are judged by their own signature, never by a history: the mark may already be
past them, so a listing with a hole would remove them for good. Before the reads, `getSignatureStatuses` with history
search is asked for each:

- finalized: the transaction is read again and its transfers become finalized;
- finalized as failed: deleted;
- unknown, from a node at least as far as a `finalized` slot that has passed the transfer: marked `Dropped`;
- pending or any error: kept as it is.

A `Dropped` transfer counts as not arrived, stays in the store and is asked about by every scan. Deleting it and
rereading its histories was rejected: while the node with the hole keeps answering, the reread moves its mark past
the payment again. The price is a row per fork-dropped payment and, when anything is not finalized, one
`getEpochInfo` and one `getSignatureStatuses` per 256 signatures in each scan.

**Remaining risk.** A node whose ledger has holes, or a third-party service that ignores `minContextSlot`, can answer
with a shorter history. The library cannot tell it from a complete one, so a payment never seen before may stay unseen.
A transfer already stored returns as soon as a node knows its signature.

**Limits.** A history that grows faster than the node lets it be read never completes; its order stays `Unknown`
unless a payment was already found. The first read of a token account walks its whole history.
