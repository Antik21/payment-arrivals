# 32. A vanished payment is reported until it is acknowledged

2027-01-01. Accepted.

A payment shown before finality can disappear with a fork or turn out to have failed. That is news about money, and a
report can be lost: the scan is cancelled after its write, or the process dies.

**Contract.** The notice is stored in the same write as the change that removes or drops the transfer.
`ScanReport.disappeared` repeats it in every report, also after a restart, until `Scanner.acknowledge` or until the
transfer is back. The application records what follows and acknowledges afterwards, so it may see one twice, never
not at all.

Rejected: a callback or a flow (neither survives a restart without the same stored notice); leaving it to the
application (it would keep its own table of everything it showed).
