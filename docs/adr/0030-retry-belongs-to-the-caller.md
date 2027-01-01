# 30. The library does not repeat requests over time

2027-01-01. Accepted.

Within one call the next node is asked when one fails (ADR 0025). Nothing is asked again after a pause.

A scan saves its progress and is safe to repeat, so the retry is the next scan. How long to wait depends on what the
library does not know: whether a screen is visible, the network returned, the person is waiting. A helper would be a
few lines with parameters for each of these. The library gives what the decision needs: `ScanReport.failures` and
`RateLimited.retryAfter`, capped at two minutes. The compiled example in the [usage guide](../usage.md) pauses longer while scans fail,
with a random part, and respects `Retry-After`.

For `sendTransaction`, `transactionOutcome` and refunds the caller repeats as ADR 0020 says.
