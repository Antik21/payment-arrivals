# 6. Cursors move only over finalized signatures

2026-12-27. Accepted.

A cursor stops before the first signature that is not finalized or could not be examined, so those are read again.
One hidden by a lagging node comes back; one lost to a fork is judged by its signature (ADR 0010).
The cost is a few repeated `getTransaction` calls until finality. ADR 0010 says how long reads are resumed and when
a disappeared transfer stops counting.

Transfers and cursors are saved in one atomic update; separately saved, a crash could skip a payment for good.
The reconciler takes the ids of incompletely scanned orders as a required argument, and answers `Unknown` for those
unless what was found already covers the amount.
