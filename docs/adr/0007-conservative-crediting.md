# 7. When in doubt, nothing is credited

2026-12-27. Accepted.

- A transaction naming several orders is credited to none of them, not to a guessed one.
- Tokens moved between the recipient's own accounts are subtracted from what arrived.
- Of two disagreeing copies of one transfer, the smaller amount counts.
- Missing balance arrays, a missing `meta.err` or a mismatching signature are errors, never zero or success.
- A refund destination is never guessed (ADR 0011).
