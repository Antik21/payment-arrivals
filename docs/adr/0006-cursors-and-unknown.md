# 6. Cursors move only over finalized signatures

2026-12-27. Accepted.

What is stored as read never passes a signature that is not finalized, so those are read again. One that is finalized
and could not be examined is kept by name and asked again (ADR 0025).
One hidden by a lagging node comes back; one lost to a fork is judged by its signature (ADR 0010).
The cost is a few repeated `getTransaction` calls until finality. ADR 0010 says how long reads are resumed and when
a disappeared transfer stops counting.

Transfers and reading positions are saved in one atomic update; separately saved, a crash could skip a payment for good.
The reconciler takes the scan report, which names the orders read completely, and answers `Unknown` for every other
one unless what was found already covers the amount: a forgotten order cannot look unpaid.
