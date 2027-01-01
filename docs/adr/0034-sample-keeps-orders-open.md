# 34. The sample does not close orders

2027-01-01. Accepted. Follows ADR 0031.

`Scanner.close` stops keeping what a settled order needs. The sample never calls it: it passes every stored order to
both `scan` and the reconciler, so there are no `closedPayments` to explain, and a late or second payment stays on its
order, where the refund is. Closing would need the app to keep the transfers itself for receipts and late refunds.

**Cost.** Each poll reads every reference the sample ever made. Measured against a node with the public devnet limit of
40 history requests in 10 s, over the first 10 minutes of a newly created order: with 20 or 30 older orders it is never
"could not check"; with 40 it is 50% of the time, with 50 it is 60%, with 60 it is 65%, and its code is hidden for as
long. The threshold is about as many orders as the node answers in one window. Accepted for a devnet demo. A real
application has to close settled orders (`docs/storage.md`).
