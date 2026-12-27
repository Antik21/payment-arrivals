# 2. Payments are detected by balance changes, not by instructions

2026-12-27. Accepted.

Wallets add their own instructions and a transfer can be nested inside another program, so matching an expected instruction list rejects real payments.
The change of the recipient's own token account is what was really received. The cost: `getTransaction` is needed for every new signature.
