# 28. The store keeps strings that only the library reads

2027-01-01. Accepted. Replaces the store contract of ADR 0010.

`ScanStore` had typed histories and resume points: the insides of the scanner were public API, and every change to it
changed the application's database.

**Contract.** `read(): Map<String, String>` and `write(changes: Map<String, String?>)`: a null value deletes, one
call is atomic, and what `read` returned does not change with later writes. `checkScanStore` in `:testing` tests an
implementation; given a factory it also reopens the store. Keys and values are kept exactly.

**Format.** One entry per transfer, per read history, per vanished payment not yet acknowledged (ADR 0032) and per
closed order (ADR 0031). Every value names its version and the genesis hash of its cluster.

**One cluster.** A scan or `stored()` that meets an entry of another cluster throws `StoreClusterException` before
anything is read or written: such data is neither used nor deleted.

**An entry this version cannot read** (corrupt, another version, an unknown key) is deleted after every reading
position, and the histories are read again. The positions go first, in a write of their own, so that a store which
applies half a change cannot keep a position past a lost transfer. Positions of all addresses go: an unreadable value
does not say whose it was. Until the reads end, the orders are not complete, so nothing looks unpaid. Rejected:
skipping the entry (a position past it hides a payment for good), throwing (a scan would never run again). A closed
order is known by its key alone and is never dropped.

**Reading.** `Scanner.stored()` returns what is stored as a `ScanReport` with no complete order, without a request.

**Tests of an application.** `fillScanStore` of `:testing` writes transfers and vanished payments in this format,
through an opt-in function of `:core` that promises nothing. How far histories were read cannot be filled in: a test
of complete orders builds its `ScanReport` itself or scans a fake node.

**Costs.** An upgrade that raises the version reads everything again. A transfer whose history no node has any more is
then lost from the store; its order stays `Unknown`.
